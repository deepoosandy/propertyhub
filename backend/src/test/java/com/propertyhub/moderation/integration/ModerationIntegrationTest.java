package com.propertyhub.moderation.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.listing.application.ListingExpiryJob;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** REQ-002 moderation flows against MySQL: queue, decisions, broker verification, expiry, renew. */
@Testcontainers(disabledWithoutDocker = true)
class ModerationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_855_500_000L);
  private static final AtomicInteger CITY_SEQ = new AtomicInteger();
  private static final String QUEUE = "/api/v1/admin/moderation/properties";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private ListingExpiryJob expiryJob;

  private record Caller(long id, String publicId, String bearer) {}

  private Caller user(String... extraRoles) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Test User', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    List<String> roles = new ArrayList<>(List.of("USER"));
    roles.addAll(List.of(extraRoles));
    for (String role : roles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role);
    }
    return new Caller(id, publicId, "Bearer " + tokens.issue(publicId, roles).value());
  }

  /** A test city (isolates the queue) with the given listing expiry; locality "main-market". */
  private String city(Integer expiryDays) {
    String slug = "moderation-city-" + CITY_SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, ? from states where code = 'UP'",
        Ulid.generate(),
        "Moderation " + slug,
        slug,
        expiryDays);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    return slug;
  }

  private ResultActions send(MockHttpServletRequestBuilder request, Caller c, String content)
      throws Exception {
    if (c != null) {
      request.header("Authorization", c.bearer());
    }
    if (content != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(content);
    }
    return mvc.perform(request);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private String create(Caller c, String citySlug, String localitySlug) throws Exception {
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Moderated flat for sale",
         "citySlug":"%s","localitySlug":"%s","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(citySlug, localitySlug);
    return read(send(post("/api/v1/properties"), c, body).andExpect(status().isCreated()))
        .get("id")
        .asText();
  }

  private String submitted(Caller c, String citySlug) throws Exception {
    String id = create(c, citySlug, "main-market");
    send(post("/api/v1/properties/" + id + "/submit"), c, null).andExpect(status().isOk());
    return id;
  }

  private ResultActions decide(Caller staff, String id, String body) throws Exception {
    return send(post(QUEUE + "/" + id + "/decision"), staff, body);
  }

  private JsonNode detail(String id, Caller c) throws Exception {
    return read(send(get("/api/v1/properties/" + id), c, null).andExpect(status().isOk()));
  }

  private List<Map<String, Object>> audit(String type, long targetId) {
    return jdbc.queryForList(
        "select action, reason_code, note, moderator_user_id from moderation_actions"
            + " where target_type = ? and target_id = ? order by id",
        type,
        targetId);
  }

  private long internalId(String publicId) {
    return jdbc.queryForObject(
        "select id from properties where public_id = ?", Long.class, publicId);
  }

  private Instant column(String column, String publicId) {
    Timestamp ts =
        jdbc.queryForObject(
            "select " + column + " from properties where public_id = ?", Timestamp.class, publicId);
    return ts == null ? null : ts.toInstant();
  }

  @Test
  void queueIsOldestFirstAndApprovePublishesWithCityExpiry() throws Exception {
    Caller moderator = user("MODERATOR");
    String citySlug = city(90);
    String first = submitted(user(), citySlug);
    String second = submitted(user(), citySlug);

    JsonNode queue =
        read(send(get(QUEUE).param("city", citySlug), moderator, null).andExpect(status().isOk()));
    assertThat(queue.get("totalItems").asInt()).isEqualTo(2);
    assertThat(queue.get("items").get(0).get("id").asText()).isEqualTo(first);
    assertThat(queue.get("items").get(1).get("id").asText()).isEqualTo(second);
    assertThat(queue.get("items").get(0).get("status").asText()).isEqualTo("PENDING_REVIEW");

    // anonymous cannot see it before approval
    send(get("/api/v1/properties/" + first), null, null).andExpect(status().isNotFound());

    decide(moderator, first, "{\"action\":\"APPROVE\",\"note\":\"Looks fine\"}")
        .andExpect(status().isOk());
    JsonNode live = detail(first, null);
    assertThat(live.get("status").asText()).isEqualTo("ACTIVE");
    Instant published = Instant.parse(live.get("publishedAt").asText());
    Instant expires = Instant.parse(live.get("expiresAt").asText());
    assertThat(Duration.between(published, expires)).isEqualTo(Duration.ofDays(90));

    JsonNode after =
        read(send(get(QUEUE).param("city", citySlug), moderator, null).andExpect(status().isOk()));
    assertThat(after.get("totalItems").asInt()).isEqualTo(1);
    JsonNode active =
        read(
            send(get(QUEUE).param("city", citySlug).param("status", "ACTIVE"), moderator, null)
                .andExpect(status().isOk()));
    assertThat(active.get("items").get(0).get("id").asText()).isEqualTo(first);

    List<Map<String, Object>> rows = audit("PROPERTY", internalId(first));
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).get("action")).isEqualTo("APPROVE");
    assertThat(rows.get(0).get("note")).isEqualTo("Looks fine");
    assertThat(((Number) rows.get(0).get("moderator_user_id")).longValue())
        .isEqualTo(moderator.id());

    // approving again is an invalid transition and writes no audit row
    decide(moderator, first, "{\"action\":\"APPROVE\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    assertThat(audit("PROPERTY", internalId(first))).hasSize(1);
  }

  @Test
  void seededLucknowGivesNinetyDaysAndCityWithoutExpiryNeverExpires() throws Exception {
    Caller admin = user("ADMIN");
    Caller owner = user();
    String lucknow = create(owner, "lucknow", "gomti-nagar");
    send(post("/api/v1/properties/" + lucknow + "/submit"), owner, null).andExpect(status().isOk());
    decide(admin, lucknow, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    assertThat(Duration.between(column("published_at", lucknow), column("expires_at", lucknow)))
        .isEqualTo(Duration.ofDays(90));

    String noExpiry = submitted(user(), city(null));
    decide(admin, noExpiry, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    assertThat(column("expires_at", noExpiry)).isNull();
  }

  @Test
  void rejectionIsShownToPosterOnlyAndClearedOnResubmit() throws Exception {
    Caller moderator = user("MODERATOR");
    Caller owner = user();
    String id = submitted(owner, city(90));

    decide(moderator, id, "{\"action\":\"REJECT\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("REASON_CODE_REQUIRED"));
    decide(moderator, id, "{\"action\":\"REJECT\",\"reasonCode\":\"NOT_A_CODE\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REASON_CODE"));
    decide(moderator, id, "{\"action\":\"VERIFY\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("ACTION_NOT_APPLICABLE"));

    decide(
            moderator,
            id,
            "{\"action\":\"REJECT\",\"reasonCode\":\"POOR_PHOTOS\",\"note\":\"Add real photos\"}")
        .andExpect(status().isOk());
    JsonNode rejected = detail(id, owner);
    assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
    assertThat(rejected.get("rejectionReason").asText()).isEqualTo("POOR_PHOTOS");
    assertThat(rejected.get("rejectionNote").asText()).isEqualTo("Add real photos");
    send(get("/api/v1/properties/" + id), user(), null).andExpect(status().isNotFound());

    JsonNode resubmitted =
        read(
            send(post("/api/v1/properties/" + id + "/submit"), owner, null)
                .andExpect(status().isOk()));
    assertThat(resubmitted.get("status").asText()).isEqualTo("PENDING_REVIEW");
    assertThat(resubmitted.has("rejectionReason")).isFalse();
    assertThat(resubmitted.has("rejectionNote")).isFalse();

    List<Map<String, Object>> rows = audit("PROPERTY", internalId(id));
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).get("action")).isEqualTo("REJECT");
    assertThat(rows.get(0).get("reason_code")).isEqualTo("POOR_PHOTOS");
  }

  @Test
  void suspendHidesAndReinstateRestoresOrExpires() throws Exception {
    Caller admin = user("ADMIN");
    String id = submitted(user(), city(90));
    decide(admin, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());

    decide(admin, id, "{\"action\":\"SUSPEND\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("REASON_CODE_REQUIRED"));
    decide(admin, id, "{\"action\":\"SUSPEND\",\"reasonCode\":\"PROHIBITED_CONTENT\"}")
        .andExpect(status().isOk());
    send(get("/api/v1/properties/" + id), null, null).andExpect(status().isNotFound());
    decide(admin, id, "{\"action\":\"REINSTATE\"}").andExpect(status().isOk());
    assertThat(detail(id, null).get("status").asText()).isEqualTo("ACTIVE");

    decide(admin, id, "{\"action\":\"SUSPEND\",\"reasonCode\":\"OTHER\"}")
        .andExpect(status().isOk());
    jdbc.update(
        "update properties set expires_at = now(6) - interval 1 day where public_id = ?", id);
    decide(admin, id, "{\"action\":\"REINSTATE\"}").andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "select status from properties where public_id = ?", String.class, id))
        .isEqualTo("EXPIRED");

    assertThat(audit("PROPERTY", internalId(id)))
        .extracting(r -> r.get("action"))
        .containsExactly("APPROVE", "SUSPEND", "REINSTATE", "SUSPEND", "REINSTATE");
    decide(admin, Ulid.generate(), "{\"action\":\"APPROVE\"}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
  }

  @Test
  void adminVerifiesBrokerWhoCanThenPost() throws Exception {
    Caller admin = user("ADMIN");
    Caller moderator = user("MODERATOR");
    Caller broker = user("BROKER");
    jdbc.update(
        "insert into broker_profiles (user_id, operating_city_ids, verification_status,"
            + " created_at, updated_at) values (?, '[1]', 'PENDING', now(6), now(6))",
        broker.id());
    String verification = "/api/v1/admin/brokers/" + broker.publicId() + "/verification";
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Broker flat for sale",
         "citySlug":"lucknow","localitySlug":"gomti-nagar","price":4500000,
         "area":{"value":1000,"unit":"SQFT"}}
        """;
    send(post("/api/v1/properties"), broker, body)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));

    send(post(verification), moderator, "{\"action\":\"VERIFY\"}")
        .andExpect(status().isForbidden());
    send(post(verification), admin, "{\"action\":\"VERIFY\",\"note\":\"RERA checked\"}")
        .andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "select verified_at is not null from broker_profiles where user_id = ?",
                Boolean.class,
                broker.id()))
        .isTrue();
    send(post("/api/v1/properties"), broker, body).andExpect(status().isCreated());
    send(post(verification), admin, "{\"action\":\"VERIFY\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

    send(post(verification), admin, "{\"action\":\"REJECT\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("REASON_CODE_REQUIRED"));
    send(post(verification), admin, "{\"action\":\"REJECT\",\"reasonCode\":\"RERA_INVALID\"}")
        .andExpect(status().isOk());
    // REQ-003 r9: a rejected applicant loses BROKER and goes back to posting as an owner
    send(post("/api/v1/properties"), broker, body)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.posterType").value("OWNER"));

    assertThat(audit("BROKER_PROFILE", broker.id()))
        .extracting(r -> r.get("action"))
        .containsExactly("VERIFY", "REJECT");

    send(
            post("/api/v1/admin/brokers/" + user().publicId() + "/verification"),
            admin,
            "{\"action\":\"VERIFY\"}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BROKER_PROFILE_NOT_FOUND"));
  }

  @Test
  void expiryJobFlipsExpiredListingsAndRenewGoesBackThroughReview() throws Exception {
    Caller moderator = user("MODERATOR");
    Caller owner = user();
    String citySlug = city(90);
    String id = submitted(owner, citySlug);
    decide(moderator, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    Instant firstExpiry = column("expires_at", id);

    // renew of a live listing is not allowed
    send(post("/api/v1/properties/" + id + "/status"), owner, "{\"action\":\"RENEW\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

    jdbc.update(
        "update properties set expires_at = now(6) - interval 1 minute where public_id = ?", id);
    assertThat(expiryJob.run()).isGreaterThanOrEqualTo(1);
    assertThat(expiryJob.run()).isZero();
    assertThat(detail(id, owner).get("status").asText()).isEqualTo("EXPIRED");
    send(get("/api/v1/properties/" + id), null, null).andExpect(status().isNotFound());

    JsonNode renewed =
        read(
            send(post("/api/v1/properties/" + id + "/status"), owner, "{\"action\":\"RENEW\"}")
                .andExpect(status().isOk()));
    assertThat(renewed.get("status").asText()).isEqualTo("PENDING_REVIEW");
    JsonNode queue =
        read(send(get(QUEUE).param("city", citySlug), moderator, null).andExpect(status().isOk()));
    assertThat(queue.get("items").get(0).get("id").asText()).isEqualTo(id);

    decide(moderator, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    JsonNode live = detail(id, null);
    assertThat(live.get("status").asText()).isEqualTo("ACTIVE");
    Instant newExpiry = Instant.parse(live.get("expiresAt").asText());
    assertThat(newExpiry).isAfter(firstExpiry);
    assertThat(Duration.between(Instant.parse(live.get("publishedAt").asText()), newExpiry))
        .isEqualTo(Duration.ofDays(90));
  }

  @Test
  void renewIsBlockedByOwnerFreeListingLimit() throws Exception {
    Caller moderator = user("MODERATOR");
    Caller owner = user();
    String citySlug = city(90);
    String expired = submitted(owner, citySlug);
    decide(moderator, expired, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    jdbc.update("update properties set status = 'EXPIRED' where public_id = ?", expired);
    String live = submitted(owner, citySlug);
    decide(moderator, live, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());

    send(post("/api/v1/properties/" + expired + "/status"), owner, "{\"action\":\"RENEW\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"));
    assertThat(
            jdbc.queryForObject(
                "select status from properties where public_id = ?", String.class, expired))
        .isEqualTo("EXPIRED");
  }

  // ---------------------------------------------------------------- T-018 decisions

  @Test
  void moderatorsCannotDecideOnTheirOwnListingOrBrokerProfile() throws Exception {
    Caller posterModerator = user("MODERATOR");
    Caller other = user("MODERATOR");
    String id = submitted(posterModerator, city(90));
    for (String action : List.of("APPROVE", "REJECT", "SUSPEND", "REINSTATE")) {
      decide(posterModerator, id, "{\"action\":\"" + action + "\",\"reasonCode\":\"OTHER\"}")
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("SELF_MODERATION_NOT_ALLOWED"));
    }
    assertThat(audit("PROPERTY", internalId(id))).isEmpty();
    decide(other, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());

    Caller adminBroker = user("ADMIN", "BROKER");
    jdbc.update(
        "insert into broker_profiles (user_id, operating_city_ids, verification_status,"
            + " created_at, updated_at) values (?, '[1]', 'PENDING', now(6), now(6))",
        adminBroker.id());
    send(
            post("/api/v1/admin/brokers/" + adminBroker.publicId() + "/verification"),
            adminBroker,
            "{\"action\":\"VERIFY\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("SELF_MODERATION_NOT_ALLOWED"));
    assertThat(audit("BROKER_PROFILE", adminBroker.id())).isEmpty();
  }

  @Test
  void staleVersionIsAConflictAndQueueExposesTheVersion() throws Exception {
    Caller moderator = user("MODERATOR");
    Caller owner = user();
    String citySlug = city(90);
    String id = submitted(owner, citySlug);
    JsonNode item =
        read(send(get(QUEUE).param("city", citySlug), moderator, null).andExpect(status().isOk()))
            .get("items")
            .get(0);
    int version = item.get("version").asInt();

    decide(moderator, id, "{\"action\":\"APPROVE\",\"version\":" + (version + 1) + "}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    assertThat(audit("PROPERTY", internalId(id))).isEmpty();
    decide(moderator, id, "{\"action\":\"APPROVE\",\"version\":" + version + "}")
        .andExpect(status().isOk());
    decide(
            moderator,
            id,
            "{\"action\":\"SUSPEND\",\"reasonCode\":\"OTHER\",\"version\":" + version + "}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
  }

  @Test
  void queueRejectsDrafts() throws Exception {
    send(get(QUEUE).param("status", "DRAFT"), user("MODERATOR"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void reinstateRestoresPausedListing() throws Exception {
    Caller moderator = user("MODERATOR");
    Caller owner = user();
    String id = submitted(owner, city(90));
    decide(moderator, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    send(post("/api/v1/properties/" + id + "/status"), owner, "{\"action\":\"PAUSE\"}")
        .andExpect(status().isOk());
    decide(moderator, id, "{\"action\":\"SUSPEND\",\"reasonCode\":\"OTHER\"}")
        .andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "select status_before_suspension from properties where public_id = ?",
                String.class,
                id))
        .isEqualTo("PAUSED");
    decide(moderator, id, "{\"action\":\"REINSTATE\"}").andExpect(status().isOk());
    assertThat(detail(id, owner).get("status").asText()).isEqualTo("PAUSED");
    assertThat(
            jdbc.queryForObject(
                "select status_before_suspension from properties where public_id = ?",
                String.class,
                id))
        .isNull();
  }

  @Test
  void expiryJobSkipsSoftDeletedListings() throws Exception {
    Caller moderator = user("MODERATOR");
    Caller owner = user();
    String id = submitted(owner, city(90));
    decide(moderator, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    jdbc.update(
        "update properties set expires_at = now(6) - interval 1 minute, deleted_at = now(6)"
            + " where public_id = ?",
        id);
    expiryJob.run();
    assertThat(
            jdbc.queryForObject(
                "select status from properties where public_id = ?", String.class, id))
        .isEqualTo("ACTIVE");
  }
}
