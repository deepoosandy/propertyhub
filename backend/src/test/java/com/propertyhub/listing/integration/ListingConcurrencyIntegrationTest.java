package com.propertyhub.listing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.listing.application.AreaInput;
import com.propertyhub.listing.application.ListingService;
import com.propertyhub.listing.application.PropertyInput;
import com.propertyhub.listing.domain.AreaUnit;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.StatusAction;
import com.propertyhub.listing.domain.TransactionType;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Review fixes against MySQL: submit race, flush-time version conflict, N+1, strict checks. */
@Testcontainers(disabledWithoutDocker = true)
class ListingConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Autowired private ListingService listings;
  @Autowired private PropertyRepository properties;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private EntityManagerFactory emf;

  private record Caller(long id, String publicId) {}

  private Caller user() {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, full_name, created_at, updated_at)"
            + " values (?, ?, 'Race User', now(6), now(6))",
        publicId,
        "+91"
            + (7_000_000_000L
                + Math.floorMod(
                    java.util.UUID.randomUUID().getMostSignificantBits(), 2_999_999_999L)));
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(id, publicId);
  }

  private static PropertyInput input(String title) {
    return new PropertyInput(
        TransactionType.SALE,
        PropertyType.APARTMENT,
        title,
        null,
        "lucknow",
        "gomti-nagar",
        null,
        null,
        null,
        null,
        null,
        null,
        5_000_000L,
        null,
        null,
        null,
        new AreaInput(new BigDecimal("1200"), AreaUnit.SQFT),
        2,
        2,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        List.of("LIFT"),
        null,
        null);
  }

  private String draft(Caller c, String title) {
    return listings.create(c.publicId(), input(title)).id();
  }

  @Test
  void parallelSubmitsByOneOwnerLetExactlyOneThrough() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < 5; round++) {
        Caller owner = user();
        String a = draft(owner, "Race listing number one");
        String b = draft(owner, "Race listing number two");
        CyclicBarrier start = new CyclicBarrier(2);
        List<CompletableFuture<String>> results = new ArrayList<>();
        for (String id : List.of(a, b)) {
          results.add(
              CompletableFuture.supplyAsync(
                  () -> {
                    try {
                      start.await(5, TimeUnit.SECONDS);
                      return listings.submit(owner.publicId(), id).status().name();
                    } catch (ConflictException e) {
                      return e.getCode();
                    } catch (Exception e) {
                      throw new IllegalStateException(e);
                    }
                  },
                  pool));
        }
        List<String> outcomes = new ArrayList<>();
        for (var r : results) {
          outcomes.add(r.get(30, TimeUnit.SECONDS));
        }
        assertThat(outcomes)
            .as("round %d", round)
            .containsExactlyInAnyOrder("PENDING_REVIEW", "LISTING_LIMIT_REACHED");
        assertThat(
                jdbc.queryForObject(
                    "select count(*) from properties where posted_by_user_id = ?"
                        + " and status = 'PENDING_REVIEW'",
                    Integer.class,
                    owner.id()))
            .isEqualTo(1);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void concurrentChangeDetectedAtFlushIsOptimisticLockFailure() {
    Caller owner = user();
    String id = draft(owner, "Version conflict listing");
    jdbc.update("update properties set status = 'ACTIVE' where public_id = ?", id);

    assertThatThrownBy(() ->
            tx.executeWithoutResult(status -> {
              var p = properties.findByPublicIdAndDeletedAtIsNull(id).orElseThrow();
              // another request commits a change in between (own connection, own tx)
              CompletableFuture.runAsync(() ->
                      jdbc.update(
                          "update properties set version = version + 1" + " where public_id = ?",
                          id))
                  .join();
              p.apply(StatusAction.PAUSE);
              properties.flush();
            }))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  void myListingsQueryCountDoesNotGrowWithPageSize() {
    Caller few = user();
    Caller many = user();
    for (int i = 0; i < 2; i++) {
      withPhotoAndAmenity(draft(few, "Few listing number " + i));
    }
    for (int i = 0; i < 8; i++) {
      withPhotoAndAmenity(draft(many, "Many listing number " + i));
    }
    Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      assertThat(listings.myListings(few.publicId(), null, 0, 20).items()).hasSize(2);
      long forTwo = stats.getPrepareStatementCount();
      stats.clear();
      assertThat(listings.myListings(many.publicId(), null, 0, 20).items()).hasSize(8);
      long forEight = stats.getPrepareStatementCount();
      assertThat(forEight).isEqualTo(forTwo);
    } finally {
      stats.setStatisticsEnabled(false);
    }
  }

  private void withPhotoAndAmenity(String publicId) {
    long id =
        jdbc.queryForObject("select id from properties where public_id = ?", Long.class, publicId);
    jdbc.update(
        "insert into property_media (property_id, media_asset_id, sort_order, is_cover)"
            + " values (?, ?, 0, true)",
        id,
        900_000L + id);
  }

  @Test
  void enumChecksAreCaseSensitiveAndUploadsUniquePerOwner() {
    Caller owner = user();
    String id = draft(owner, "Case sensitive listing");
    assertThatThrownBy(
            () -> jdbc.update("update properties set status = 'active' where public_id = ?", id))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () -> jdbc.update("update properties set area_unit = 'sqft' where public_id = ?", id))
        .isInstanceOf(DataAccessException.class);

    String insert =
        "insert into media_assets (public_id, owner_user_id, kind, storage_key, mime_type,"
            + " size_bytes, checksum_sha256, status) values (?, ?, 'IMAGE', ?, 'image/jpeg', 1, ?,"
            + " 'PROCESSED')";
    String checksum = "a".repeat(64);
    jdbc.update(insert, Ulid.generate(), owner.id(), "k/" + Ulid.generate(), checksum);
    assertThatThrownBy(() ->
            jdbc.update(insert, Ulid.generate(), owner.id(), "k/" + Ulid.generate(), checksum))
        .isInstanceOf(DuplicateKeyException.class);
    assertThatThrownBy(() ->
            jdbc.update(
                insert.replace("'PROCESSED'", "'processed'"),
                Ulid.generate(),
                owner.id(),
                "k/" + Ulid.generate(),
                "b".repeat(64)))
        .isInstanceOf(DataAccessException.class);
  }
}
