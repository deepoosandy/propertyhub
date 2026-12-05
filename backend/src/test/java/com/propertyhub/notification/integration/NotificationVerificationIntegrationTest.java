package com.propertyhub.notification.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.EnquiryCommand;
import com.propertyhub.crm.application.EnquiryService;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** QA verification of T-012a (REQ-004 rule 2, due-time inbox rule) against MySQL. */
@Testcontainers(disabledWithoutDocker = true)
class NotificationVerificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_944_400_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();
  private static final String BASE = "/api/v1/me/notifications";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private EnquiryService enquiryService;
  @Autowired private NotificationApi api;
  @Autowired private NotificationRepository repository;
  @Autowired private CapturingOtpSender otpSender;

  private record Caller(long id, String publicId, String phone, String bearer) {}

  private Caller user() {
    String publicId = Ulid.generate();
    String phone = "+91" + PHONES.incrementAndGet();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Profile Name', now(6), now(6))",
        publicId,
        phone);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(
        id, publicId, phone, "Bearer " + tokens.issue(publicId, List.of("USER")).value());
  }

  private static String ip() {
    int n = SEQ.incrementAndGet();
    return "10.46." + (n / 250) + "." + (n % 250 + 1);
  }

  private String listing(Caller poster) throws Exception {
    String slug = "qa-notify-city-" + SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "QA Notify " + slug,
        slug);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"QA verification flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(slug);
    String id =
        read(mvc.perform(
                    post("/api/v1/properties")
                        .header("Authorization", poster.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    jdbc.update(
        "update properties set status = 'ACTIVE', published_at = now(6),"
            + " expires_at = now(6) + interval 90 day where public_id = ?",
        id);
    return id;
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private ResultActions enquire(String listing, Caller buyer, String body, String ip)
      throws Exception {
    var request =
        post("/api/v1/properties/" + listing + "/enquiries")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
            .with(r -> {
              r.setRemoteAddr(ip);
              return r;
            });
    if (buyer != null) {
      request.header("Authorization", buyer.bearer());
    }
    return mvc.perform(request);
  }

  private int enquiryCount(String listing) {
    return jdbc.queryForObject(
        "select enquiry_count from properties where public_id = ?", Integer.class, listing);
  }

  private long version(String listing) {
    return jdbc.queryForObject(
        "select version from properties where public_id = ?", Long.class, listing);
  }

  private List<Map<String, Object>> rowsFor(Long userId, String phone) {
    return jdbc.queryForList(
        "select channel, template_code, recipient, user_id, status, attempts, target_type,"
            + " target_public_id, cast(payload as char) as payload"
            + " from notifications where user_id <=> ? or recipient = ? order by id",
        userId,
        phone);
  }

  private static List<String> kinds(List<Map<String, Object>> rows) {
    return rows.stream().map(r -> r.get("channel") + " " + r.get("template_code")).toList();
  }

  private JsonNode getJson(String url, Caller c) throws Exception {
    return read(
        mvc.perform(get(url).header("Authorization", c.bearer())).andExpect(status().isOk()));
  }

  private long unread(Caller c) throws Exception {
    return getJson(BASE + "/unread-count", c).get("count").asLong();
  }

  // ---------------------------------------------------------------- enquiry -> notifications

  @Test
  void signedOutBuyerGetsSmsOnlyWithDefaultNameAndNoPhoneInPayload() throws Exception {
    Caller poster = user();
    String listing = listing(poster);
    String phone = "+91" + PHONES.incrementAndGet();
    String challenge =
        read(mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"ENQUIRY\"}")
                        .with(r -> {
                          r.setRemoteAddr(ip());
                          return r;
                        }))
                .andExpect(status().isAccepted()))
            .get("challengeId")
            .asText();
    enquire(
            listing,
            null,
            "{\"phone\":\"%s\",\"otpChallengeId\":\"%s\",\"otpCode\":\"%s\"}"
                .formatted(phone, challenge, otpSender.lastCode(phone)),
            ip())
        .andExpect(status().isCreated());

    List<Map<String, Object>> buyerRows = rowsFor(null, phone);
    assertThat(kinds(buyerRows)).containsExactly("SMS ENQUIRY_CONFIRMATION");
    assertThat(buyerRows.get(0).get("user_id")).isNull();
    assertThat(buyerRows.get(0).get("target_type")).isNull();
    List<Map<String, Object>> posterRows = rowsFor(poster.id(), poster.phone());
    assertThat(kinds(posterRows))
        .containsExactly("SMS ENQUIRY_RECEIVED", "IN_APP ENQUIRY_RECEIVED");
    assertThat(posterRows.get(1).get("target_type")).isEqualTo("LEAD");
    assertThat(posterRows.get(1).get("status")).isEqualTo("SENT");
    for (Map<String, Object> r : List.of(buyerRows.get(0), posterRows.get(0), posterRows.get(1))) {
      String payload = (String) r.get("payload");
      assertThat(payload).contains("A buyer").doesNotContain(phone.substring(3));
      assertThat(payload).doesNotContain(poster.phone().substring(3));
    }
    assertThat(enquiryCount(listing)).isEqualTo(1);

    // Contract shape: required fields present, target nested, no internal ids.
    JsonNode item = getJson(BASE, poster).get("items").get(0);
    assertThat(item.get("id").asText()).hasSize(26);
    assertThat(item.get("type").asText()).isEqualTo("ENQUIRY_RECEIVED");
    assertThat(item.get("read").asBoolean()).isFalse();
    assertThat(item.has("readAt")).isFalse();
    assertThat(item.get("createdAt").asText()).isNotBlank();
    assertThat(item.get("target").size()).isEqualTo(2);
    assertThat(item.get("target").get("publicId").asText()).hasSize(26);
    assertThat(item.toString()).doesNotContain(phone.substring(3));
  }

  @Test
  void repeatEnquiryOnExistingLeadAlertsAgainWithTheSameLeadTarget() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String listing = listing(poster);
    enquire(listing, buyer, "{\"name\":\"Asha\"}", ip()).andExpect(status().isCreated());
    // Move the first enquiry out of the 24 h window.
    jdbc.update(
        "update enquiries set created_at = created_at - interval 25 hour where buyer_phone = ?",
        buyer.phone());
    enquire(listing, buyer, "{\"name\":\"Asha\"}", ip()).andExpect(status().isCreated());

    String leadId =
        jdbc.queryForObject(
            "select public_id from leads where owner_user_id = ?", String.class, poster.id());
    List<Map<String, Object>> posterInApp =
        rowsFor(poster.id(), poster.phone()).stream()
            .filter(r -> "IN_APP".equals(r.get("channel")))
            .toList();
    assertThat(posterInApp).hasSize(2);
    assertThat(posterInApp)
        .allSatisfy(r -> assertThat(r.get("target_public_id")).isEqualTo(leadId));
    assertThat(kinds(rowsFor(buyer.id(), buyer.phone())))
        .containsExactly(
            "SMS ENQUIRY_CONFIRMATION",
            "IN_APP ENQUIRY_CONFIRMATION",
            "SMS ENQUIRY_CONFIRMATION",
            "IN_APP ENQUIRY_CONFIRMATION");
    assertThat(enquiryCount(listing)).isEqualTo(2);
    assertThat(unread(poster)).isEqualTo(2);
  }

  @Test
  void failedEnquiriesWriteNoNotificationAndNoCount() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String listing = listing(poster);

    // OWN_LISTING_ENQUIRY
    enquire(listing, poster, "{}", ip())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OWN_LISTING_ENQUIRY"));
    assertThat(rowsFor(poster.id(), poster.phone())).isEmpty();
    assertThat(enquiryCount(listing)).isZero();

    // ENQUIRY_TOO_SOON after one successful enquiry
    enquire(listing, buyer, "{}", ip()).andExpect(status().isCreated());
    enquire(listing, buyer, "{}", ip())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("ENQUIRY_TOO_SOON"));
    assertThat(rowsFor(poster.id(), poster.phone())).hasSize(2);
    assertThat(rowsFor(buyer.id(), buyer.phone())).hasSize(2);
    assertThat(enquiryCount(listing)).isEqualTo(1);

    // RATE_LIMITED per IP (limit 30/h): burn the budget on an unknown listing, then a real one.
    Caller other = user();
    String fixedIp = "10.47.0.1";
    for (int i = 0; i < 30; i++) {
      enquire(Ulid.generate(), other, "{}", fixedIp).andExpect(status().isNotFound());
    }
    enquire(listing, other, "{}", fixedIp)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    assertThat(rowsFor(other.id(), other.phone())).isEmpty();
    assertThat(rowsFor(poster.id(), poster.phone())).hasSize(2);
    assertThat(enquiryCount(listing)).isEqualTo(1);
  }

  @Test
  void parallelEnquiriesCountExactlyAndLeaveTheListingVersionAlone() throws Exception {
    Caller poster = user();
    String listing = listing(poster);
    long versionBefore = version(listing);
    int n = 8;
    List<Caller> buyers = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      buyers.add(user());
    }
    ExecutorService pool = Executors.newFixedThreadPool(n);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (Caller b : buyers) {
        String ip = ip();
        futures.add(
            pool.submit(() -> {
              start.await();
              return enquiryService.create(
                  b.publicId(),
                  listing,
                  new EnquiryCommand(null, null, null, null, "Hi", null),
                  ip);
            }));
      }
      start.countDown();
      for (Future<?> f : futures) {
        f.get(60, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
    assertThat(enquiryCount(listing)).isEqualTo(n);
    assertThat(version(listing)).isEqualTo(versionBefore);
    assertThat(unread(poster)).isEqualTo(n);
    assertThat(
            jdbc.queryForObject(
                "select count(distinct target_public_id) from notifications"
                    + " where user_id = ? and channel = 'IN_APP'",
                Integer.class,
                poster.id()))
        .isEqualTo(n);
  }

  // ---------------------------------------------------------------- due-time inbox rule

  private String inApp(Caller c, String lead, Instant at) {
    return tx.execute(s ->
        api.enqueue(
            NotificationRequest.inApp(
                c.id(), "FOLLOW_UP_DUE", Map.of("leadName", lead, "note", "call"), at)));
  }

  @Test
  void futureItemsStayOutOfReadAllAndAppearInDueOrderOnceDue() throws Exception {
    Caller a = user();
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    String due = inApp(a, "Due", null);
    String future = inApp(a, "Later", now.plus(Duration.ofHours(2)));

    assertThat(unread(a)).isEqualTo(1);
    assertThat(getJson(BASE + "?unreadOnly=true", a).get("totalItems").asLong()).isEqualTo(1);
    // Not-yet-due item: read is a 404 (not a silent no-op) and changes nothing.
    mvc.perform(post(BASE + "/" + future + "/read").header("Authorization", a.bearer()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));

    mvc.perform(post(BASE + "/read-all").header("Authorization", a.bearer()))
        .andExpect(status().isNoContent());
    assertThat(
            jdbc.queryForObject(
                "select read_at from notifications where public_id = ?", Timestamp.class, future))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "select read_at from notifications where public_id = ?", Timestamp.class, due))
        .isNotNull();

    // Becomes due between the two existing items' times: ordered by due time, unread.
    String older = inApp(a, "Older", now.minus(Duration.ofHours(3)));
    jdbc.update(
        "update notifications set scheduled_at = ? where public_id = ?",
        Timestamp.from(now.minus(Duration.ofHours(1))),
        future);
    JsonNode page = getJson(BASE, a);
    assertThat(page.get("totalItems").asLong()).isEqualTo(3);
    assertThat(page.get("items").get(0).get("id").asText()).isEqualTo(due);
    assertThat(page.get("items").get(1).get("id").asText()).isEqualTo(future);
    assertThat(page.get("items").get(2).get("id").asText()).isEqualTo(older);
    assertThat(page.get("items").get(1).get("read").asBoolean()).isFalse();
    assertThat(Instant.parse(page.get("items").get(1).get("createdAt").asText()))
        .isEqualTo(now.minus(Duration.ofHours(1)));
    assertThat(page.get("items").get(1).has("target")).isFalse();
    assertThat(unread(a)).isEqualTo(2);
    mvc.perform(post(BASE + "/" + future + "/read").header("Authorization", a.bearer()))
        .andExpect(status().isNoContent());
    assertThat(unread(a)).isEqualTo(1);
  }

  @Test
  void anotherUsersEnquiryItemIsNotFound() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String listing = listing(poster);
    enquire(listing, buyer, "{}", ip()).andExpect(status().isCreated());
    String posterItem = getJson(BASE, poster).get("items").get(0).get("id").asText();
    mvc.perform(post(BASE + "/" + posterItem + "/read").header("Authorization", buyer.bearer()))
        .andExpect(status().isNotFound());
    mvc.perform(post(BASE + "/" + posterItem + "/read")).andExpect(status().isUnauthorized());
    assertThat(unread(poster)).isEqualTo(1);
  }

  @Test
  void dispatcherNeverClaimsInAppRows() {
    Caller a = user();
    String due = inApp(a, "Due", null);
    String future = inApp(a, "Later", Instant.now().plus(Duration.ofMinutes(5)));
    assertThat(
            jdbc.queryForList(
                "select status from notifications where public_id in (?, ?)",
                String.class,
                due,
                future))
        .containsOnly("SENT");

    // What the dispatcher would lock, even far in the future, never includes IN_APP rows.
    tx.executeWithoutResult(s -> {
      List<Notification> locked =
          repository.lockDue(Instant.now().plus(Duration.ofDays(3650)), 10_000);
      assertThat(locked)
          .noneMatch(n -> n.getPublicId().equals(due) || n.getPublicId().equals(future));
      assertThat(locked).allSatisfy(n -> assertThat(n.getChannel().name()).isNotEqualTo("IN_APP"));
      s.setRollbackOnly();
    });
    assertThat(
            jdbc.queryForObject(
                "select attempts from notifications where public_id = ?", Integer.class, future))
        .isZero();
  }
}
