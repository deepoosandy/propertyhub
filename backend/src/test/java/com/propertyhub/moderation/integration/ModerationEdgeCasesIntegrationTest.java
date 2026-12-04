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
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA (T-008): full decision x status matrix, concurrency, queue validation, real-JWT authz, audit
 * on failure, expiry job scope, broker verification edge cases and seeded city values.
 */
@Testcontainers(disabledWithoutDocker = true)
class ModerationEdgeCasesIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_855_700_000L);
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
            + " values (?, ?, now(6), 'QA User', now(6), now(6))",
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

  private String city(Integer expiryDays) {
    String slug = "qa-moderation-city-" + CITY_SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, ? from states where code = 'UP'",
        Ulid.generate(),
        "QA " + slug,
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

  private String submitted(Caller c, String citySlug) throws Exception {
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"QA moderated flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(citySlug);
    String id =
        read(send(post("/api/v1/properties"), c, body).andExpect(status().isCreated()))
            .get("id")
            .asText();
    send(post("/api/v1/properties/" + id + "/submit"), c, null).andExpect(status().isOk());
    return id;
  }

  private ResultActions decide(Caller staff, String id, String body) throws Exception {
    return send(post(QUEUE + "/" + id + "/decision"), staff, body);
  }

  private String statusOf(String publicId) {
    return jdbc.queryForObject(
        "select status from properties where public_id = ?", String.class, publicId);
  }

  private int auditCount(String publicId) {
    return jdbc.queryForObject(
        "select count(*) from moderation_actions m join properties p on p.id = m.target_id"
            + " where m.target_type = 'PROPERTY' and p.public_id = ?",
        Integer.class,
        publicId);
  }

  @Test
  void everyDecisionAgainstEveryStatusOnlyAllowedPairsSucceed() throws Exception {
    Caller moderator = user("MODERATOR");
    String citySlug = city(90);
    Map<String, Set<String>> allowed =
        Map.of(
            "APPROVE", Set.of("PENDING_REVIEW"),
            "REJECT", Set.of("PENDING_REVIEW"),
            "SUSPEND", Set.of("ACTIVE", "PAUSED"),
            "REINSTATE", Set.of("SUSPENDED"));
    Map<String, String> outcome =
        Map.of(
            "APPROVE", "ACTIVE",
            "REJECT", "REJECTED",
            "SUSPEND", "SUSPENDED",
            "REINSTATE", "ACTIVE");
    List<String> statuses =
        List.of(
            "DRAFT",
            "PENDING_REVIEW",
            "ACTIVE",
            "PAUSED",
            "REJECTED",
            "SUSPENDED",
            "SOLD",
            "RENTED",
            "EXPIRED");
    List<String> failures = new ArrayList<>();
    for (String action : allowed.keySet()) {
      for (String from : statuses) {
        String id = submitted(user(), citySlug);
        jdbc.update(
            "update properties set status = ?, expires_at = null where public_id = ?", from, id);
        int code =
            decide(moderator, id, "{\"action\":\"" + action + "\",\"reasonCode\":\"OTHER\"}")
                .andReturn()
                .getResponse()
                .getStatus();
        boolean ok = allowed.get(action).contains(from);
        String expectedStatus = ok ? outcome.get(action) : from;
        int expectedCode = ok ? 200 : 409;
        int expectedAudit = ok ? 1 : 0;
        if (code != expectedCode
            || !statusOf(id).equals(expectedStatus)
            || auditCount(id) != expectedAudit) {
          failures.add(
              action
                  + " from "
                  + from
                  + ": http="
                  + code
                  + " status="
                  + statusOf(id)
                  + " audit="
                  + auditCount(id));
        }
      }
    }
    assertThat(failures).isEmpty();
  }

  @Test
  void concurrentDecisionsOnOneListingExactlyOneWins() throws Exception {
    Caller first = user("MODERATOR");
    Caller second = user("ADMIN");
    String citySlug = city(90);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < 5; round++) {
        String id = submitted(user(), citySlug);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> approve =
            () -> {
              start.await();
              return decide(first, id, "{\"action\":\"APPROVE\"}").andReturn();
            };
        Callable<MvcResult> reject =
            () -> {
              start.await();
              return decide(second, id, "{\"action\":\"REJECT\",\"reasonCode\":\"OTHER\"}")
                  .andReturn();
            };
        Future<MvcResult> a = pool.submit(approve);
        Future<MvcResult> r = pool.submit(reject);
        start.countDown();
        int sa = a.get(30, TimeUnit.SECONDS).getResponse().getStatus();
        int sr = r.get(30, TimeUnit.SECONDS).getResponse().getStatus();
        assertThat(List.of(sa, sr)).containsExactlyInAnyOrder(200, 409);
        assertThat(statusOf(id)).isEqualTo(sa == 200 ? "ACTIVE" : "REJECTED");
        assertThat(auditCount(id)).isEqualTo(1);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void queueValidatesFiltersAndCapsPageSize() throws Exception {
    Caller moderator = user("MODERATOR");
    String citySlug = city(90);
    String otherCity = city(90);
    String mine = submitted(user(), citySlug);
    submitted(user(), otherCity);

    JsonNode page =
        read(send(get(QUEUE).param("city", citySlug), moderator, null).andExpect(status().isOk()));
    assertThat(page.get("totalItems").asInt()).isEqualTo(1);
    assertThat(page.get("items").get(0).get("id").asText()).isEqualTo(mine);

    JsonNode unknown =
        read(
            send(get(QUEUE).param("city", "no-such-city"), moderator, null)
                .andExpect(status().isOk()));
    assertThat(unknown.get("items").size()).isZero();
    assertThat(unknown.get("totalItems").asInt()).isZero();

    send(get(QUEUE).param("status", "NOT_A_STATUS"), moderator, null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    send(get(QUEUE).param("size", "51"), moderator, null).andExpect(status().isBadRequest());
    send(get(QUEUE).param("size", "0"), moderator, null).andExpect(status().isBadRequest());
    send(get(QUEUE).param("page", "-1"), moderator, null).andExpect(status().isBadRequest());
    send(get(QUEUE).param("size", "50"), moderator, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(50));

    // soft-deleted listings are not in the queue
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", mine);
    JsonNode afterDelete =
        read(send(get(QUEUE).param("city", citySlug), moderator, null).andExpect(status().isOk()));
    assertThat(afterDelete.get("totalItems").asInt()).isZero();
  }

  @Test
  void realTokensAreAuthorisedPerRole() throws Exception {
    Caller owner = user();
    String id = submitted(owner, city(90));
    String verification = "/api/v1/admin/brokers/" + owner.publicId() + "/verification";
    String approve = "{\"action\":\"APPROVE\"}";

    send(get(QUEUE), null, null).andExpect(status().isUnauthorized());
    decide(null, id, approve).andExpect(status().isUnauthorized());
    send(post(verification), null, "{\"action\":\"VERIFY\"}").andExpect(status().isUnauthorized());
    for (Caller c : List.of(owner, user("BROKER"))) {
      send(get(QUEUE), c, null).andExpect(status().isForbidden());
      decide(c, id, approve).andExpect(status().isForbidden());
      send(post(verification), c, "{\"action\":\"VERIFY\"}").andExpect(status().isForbidden());
    }
    send(post(verification), user("MODERATOR"), "{\"action\":\"VERIFY\"}")
        .andExpect(status().isForbidden());
    assertThat(statusOf(id)).isEqualTo("PENDING_REVIEW");
    assertThat(auditCount(id)).isZero();
  }

  @Test
  void invalidDecisionsWriteNoAuditAndLeaveStatus() throws Exception {
    Caller moderator = user("MODERATOR");
    String id = submitted(user(), city(90));
    decide(moderator, id, "{\"action\":\"APPROVE\",\"reasonCode\":\"NOT_A_CODE\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REASON_CODE"));
    decide(moderator, id, "{\"action\":\"REJECT\",\"reasonCode\":\"   \"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("REASON_CODE_REQUIRED"));
    decide(moderator, id, "{\"action\":\"NOPE\"}").andExpect(status().isBadRequest());
    decide(moderator, id, "{}").andExpect(status().isBadRequest());
    decide(
            moderator,
            id,
            "{\"action\":\"REJECT\",\"reasonCode\":\"OTHER\",\"note\":\""
                + "x".repeat(1001)
                + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    decide(moderator, "not-a-ulid", "{\"action\":\"APPROVE\"}").andExpect(status().isBadRequest());
    assertThat(statusOf(id)).isEqualTo("PENDING_REVIEW");
    assertThat(auditCount(id)).isZero();
  }

  @Test
  void expiryJobTouchesOnlyActiveListingsPastExpiry() throws Exception {
    Caller moderator = user("MODERATOR");
    String citySlug = city(90);
    String past = submitted(user(), citySlug);
    String future = submitted(user(), citySlug);
    String suspendedPast = submitted(user(), citySlug);
    String noExpiry = submitted(user(), city(null));
    for (String id : List.of(past, future, suspendedPast, noExpiry)) {
      decide(moderator, id, "{\"action\":\"APPROVE\"}").andExpect(status().isOk());
    }
    decide(moderator, suspendedPast, "{\"action\":\"SUSPEND\",\"reasonCode\":\"OTHER\"}")
        .andExpect(status().isOk());
    jdbc.update(
        "update properties set expires_at = now(6) - interval 1 hour where public_id in (?, ?)",
        past,
        suspendedPast);

    expiryJob.run();
    assertThat(expiryJob.run()).isZero();
    assertThat(statusOf(past)).isEqualTo("EXPIRED");
    assertThat(statusOf(future)).isEqualTo("ACTIVE");
    assertThat(statusOf(suspendedPast)).isEqualTo("SUSPENDED");
    assertThat(statusOf(noExpiry)).isEqualTo("ACTIVE");

    // reinstating the suspended listing after its period ends gives EXPIRED
    decide(moderator, suspendedPast, "{\"action\":\"REINSTATE\"}").andExpect(status().isOk());
    assertThat(statusOf(suspendedPast)).isEqualTo("EXPIRED");
    // the expired listing can no longer be suspended or approved
    decide(moderator, past, "{\"action\":\"APPROVE\"}").andExpect(status().isConflict());
  }

  @Test
  void brokerRejectionEdgeCases() throws Exception {
    Caller admin = user("ADMIN");
    Caller broker = user("BROKER");
    jdbc.update(
        "insert into broker_profiles (user_id, operating_city_ids, verification_status,"
            + " created_at, updated_at) values (?, '[1]', 'UNVERIFIED', now(6), now(6))",
        broker.id());
    String verification = "/api/v1/admin/brokers/" + broker.publicId() + "/verification";

    for (String action : List.of("APPROVE", "SUSPEND", "REINSTATE")) {
      send(post(verification), admin, "{\"action\":\"" + action + "\"}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("ACTION_NOT_APPLICABLE"));
    }
    send(post(verification), admin, "{\"action\":\"REJECT\",\"reasonCode\":\"ID_UNREADABLE\"}")
        .andExpect(status().isOk());
    send(post(verification), admin, "{\"action\":\"REJECT\",\"reasonCode\":\"ID_UNREADABLE\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    // a rejected broker can later be verified
    send(post(verification), admin, "{\"action\":\"VERIFY\"}").andExpect(status().isOk());
    send(post("/api/v1/admin/brokers/not-a-ulid/verification"), admin, "{\"action\":\"VERIFY\"}")
        .andExpect(status().isBadRequest());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "select action, reason_code, moderator_user_id from moderation_actions"
                + " where target_type = 'BROKER_PROFILE' and target_id = ? order by id",
            broker.id());
    assertThat(rows).extracting(r -> r.get("action")).containsExactly("REJECT", "VERIFY");
    assertThat(rows.get(0).get("reason_code")).isEqualTo("ID_UNREADABLE");
    assertThat(((Number) rows.get(0).get("moderator_user_id")).longValue()).isEqualTo(admin.id());
  }

  @Test
  void seededLaunchCitiesHaveExpiryAndLocalUnits() {
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "select slug, listing_expiry_days, bigha_in_sqft, biswa_in_sqft from cities"
                + " where slug in ('lucknow', 'balrampur') order by slug");
    assertThat(rows).hasSize(2);
    for (Map<String, Object> row : rows) {
      assertThat(((Number) row.get("listing_expiry_days")).intValue()).isEqualTo(90);
      assertThat((BigDecimal) row.get("bigha_in_sqft")).isEqualByComparingTo("8740");
      assertThat((BigDecimal) row.get("biswa_in_sqft")).isEqualByComparingTo("437");
    }
  }
}
