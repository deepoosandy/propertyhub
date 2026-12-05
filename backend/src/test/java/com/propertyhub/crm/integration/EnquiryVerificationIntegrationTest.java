package com.propertyhub.crm.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.api.EnquiryCreated;
import com.propertyhub.crm.application.EnquiryCommand;
import com.propertyhub.crm.application.EnquiryService;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA verification of T-011 (REQ-003): contract validation, OTP edge cases, 24 h boundary with a
 * controllable clock, lead upsert details, archived leads, rate limits, inbox visibility and the
 * after-commit {@link EnquiryCreated} event.
 */
@Testcontainers(disabledWithoutDocker = true)
class EnquiryVerificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_877_700_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();
  private static final MutableClock CLOCK =
      new MutableClock(Instant.now().truncatedTo(ChronoUnit.SECONDS));

  @TestBean(name = "clock", methodName = "mutableClock")
  private Clock clock;

  static Clock mutableClock() {
    return CLOCK;
  }

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private CapturingOtpSender otpSender;
  @Autowired private EnquiryService enquiryService;

  /** Clock tests can move; time only advances when a test says so. */
  static final class MutableClock extends Clock {
    private volatile Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration d) {
      now = now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  /** Records EnquiryCreated after commit; can force a rollback before commit for one listing. */
  static final class EventProbe {
    static final List<EnquiryCreated> COMMITTED = new CopyOnWriteArrayList<>();
    static volatile String failBeforeCommitFor;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void beforeCommit(EnquiryCreated event) {
      if (event.propertyPublicId().equals(failBeforeCommitFor)) {
        throw new IllegalStateException("forced rollback");
      }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void afterCommit(EnquiryCreated event) {
      COMMITTED.add(event);
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class ProbeConfig {
    @Bean
    EventProbe enquiryEventProbe() {
      return new EventProbe();
    }
  }

  // ------------------------------------------------------------------ fixtures

  private record Caller(long id, String publicId, String phone, String bearer) {}

  private Caller user() {
    return user("+91" + PHONES.incrementAndGet());
  }

  private Caller user(String phone) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, if(? is null, null, now(6)), 'Profile Name', now(6), now(6))",
        publicId,
        phone,
        phone);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(
        id, publicId, phone, "Bearer " + tokens.issue(publicId, List.of("USER")).value());
  }

  private static String freshPhone() {
    return "+91" + PHONES.incrementAndGet();
  }

  private static String ip() {
    int n = SEQ.incrementAndGet();
    return "10.55." + (n / 250) + "." + (n % 250 + 1);
  }

  private String city() {
    String slug = "crmv-city-" + SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "Crmv " + slug,
        slug);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    return slug;
  }

  private String listing(Caller poster) throws Exception {
    return listing(poster, "ACTIVE");
  }

  private String listing(Caller poster, String status) throws Exception {
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Verification flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(city());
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
        "update properties set status = ?, published_at = now(6),"
            + " expires_at = now(6) + interval 90 day where public_id = ?",
        status,
        id);
    return id;
  }

  private long propertyId(String publicId) {
    return jdbc.queryForObject(
        "select id from properties where public_id = ?", Long.class, publicId);
  }

  private ResultActions enquire(String listing, Caller buyer, String body) throws Exception {
    return enquire(listing, buyer, body, ip());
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
      // issued now: the test clock may have moved past the fixture token's expiry
      request.header(
          "Authorization", "Bearer " + tokens.issue(buyer.publicId(), List.of("USER")).value());
    }
    return mvc.perform(request);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private String requestOtp(String phone, String purpose) throws Exception {
    return read(mvc.perform(
                post("/api/v1/auth/otp/request")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"phone\":\"" + phone + "\",\"purpose\":\"" + purpose + "\"}")
                    .with(r -> {
                      r.setRemoteAddr(ip());
                      return r;
                    }))
            .andExpect(status().isAccepted()))
        .get("challengeId")
        .asText();
  }

  private static String anon(String phone, String challenge, String code) {
    return "{\"phone\":\"%s\",\"otpChallengeId\":\"%s\",\"otpCode\":\"%s\"}"
        .formatted(phone, challenge, code);
  }

  private static String wrong(String code) {
    return code.equals("000000") ? "111111" : "000000";
  }

  private long count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }

  private Map<String, Object> liveLead(long ownerId, String phone) {
    return jdbc.queryForMap(
        "select * from leads where owner_user_id = ? and active_phone = ?", ownerId, phone);
  }

  // ------------------------------------------------------------------ validation

  @Test
  void contractValidationRejectsBadInput() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster);
    String challenge = Ulid.generate();
    String[] bad = {
      "{\"name\":\"" + "n".repeat(101) + "\"}",
      "{\"message\":\"" + "m".repeat(1001) + "\"}",
      "{\"phone\":\"" + "9".repeat(21) + "\"}",
      "{\"otpCode\":\"12345\"}",
      "{\"otpCode\":\"12345a\"}",
      "{\"otpChallengeId\":\"" + challenge.toLowerCase() + "\"}",
    };
    for (String body : bad) {
      enquire(a, buyer, body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
    // unknown enum value: rejected as an unreadable body (project-wide MALFORMED_REQUEST)
    enquire(a, buyer, "{\"channel\":\"SMS\"}").andExpect(status().isBadRequest());
    // limits themselves are accepted
    enquire(
            a,
            buyer,
            "{\"name\":\"%s\",\"message\":\"%s\"}".formatted("n".repeat(100), "m".repeat(1000)))
        .andExpect(status().isCreated());
    assertThat(count("select count(*) from enquiries where property_id = ?", propertyId(a)))
        .isEqualTo(1);
  }

  @Test
  void anonymousBadPhoneAndMissingOtpFields() throws Exception {
    String a = listing(user());
    String challenge = Ulid.generate();
    enquire(a, null, anon("12345", challenge, "123456"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PHONE"));
    enquire(a, null, anon("+915123456789", challenge, "123456"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PHONE"));
    enquire(a, null, "{\"phone\":\"%s\",\"otpCode\":\"123456\"}".formatted(freshPhone()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_REQUIRED"));
    enquire(a, null, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_REQUIRED"));
  }

  @Test
  void everyNonActiveOrDeletedListingIsNotFound() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    for (String s :
        List.of(
            "DRAFT",
            "PENDING_REVIEW",
            "PAUSED",
            "REJECTED",
            "SUSPENDED",
            "SOLD",
            "RENTED",
            "EXPIRED")) {
      enquire(listing(poster, s), buyer, "{}")
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    }
    String deleted = listing(poster);
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", deleted);
    enquire(deleted, buyer, "{}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    enquire(Ulid.generate(), buyer, "{}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    assertThat(count("select count(*) from leads where owner_user_id = ?", poster.id())).isZero();
  }

  // ------------------------------------------------------------------ OTP

  @Test
  void loginChallengeAndOtherPhonesChallengeAreRejected() throws Exception {
    String a = listing(user());
    String phone = freshPhone();
    String login = requestOtp(phone, "LOGIN");
    enquire(a, null, anon(phone, login, otpSender.lastCode(phone)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));

    String other = freshPhone();
    String otherChallenge = requestOtp(other, "ENQUIRY");
    enquire(a, null, anon(phone, otherChallenge, otpSender.lastCode(other)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    enquire(a, null, anon(phone, Ulid.generate(), "123456"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    assertThat(count("select count(*) from enquiries where property_id = ?", propertyId(a)))
        .isZero();

    // the other phone's challenge is still usable by its owner
    enquire(a, null, anon(other, otherChallenge, otpSender.lastCode(other)))
        .andExpect(status().isCreated());
  }

  @Test
  void wrongCodesAreCountedAcrossRequestsUntilTheLimit() throws Exception {
    String a = listing(user());
    String phone = freshPhone();
    String challenge = requestOtp(phone, "ENQUIRY");
    String code = otpSender.lastCode(phone);
    for (int i = 0; i < 5; i++) {
      enquire(a, null, anon(phone, challenge, wrong(code)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    }
    enquire(a, null, anon(phone, challenge, code))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
    assertThat(
            jdbc.queryForObject(
                "select attempts from otp_challenges where public_id = ?",
                Integer.class,
                challenge))
        .isEqualTo(5);
  }

  @Test
  void expiredChallengeIsRejected() throws Exception {
    String a = listing(user());
    String phone = freshPhone();
    String challenge = requestOtp(phone, "ENQUIRY");
    CLOCK.advance(Duration.ofMinutes(5).plusSeconds(1));
    enquire(a, null, anon(phone, challenge, otpSender.lastCode(phone)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
  }

  @Test
  void anonymousPhoneOfAnExistingAccountLinksTheBuyer() throws Exception {
    String a = listing(user());
    Caller account = user();
    String challenge = requestOtp(account.phone(), "ENQUIRY");
    enquire(a, null, anon(account.phone(), challenge, otpSender.lastCode(account.phone())))
        .andExpect(status().isCreated());
    mvc.perform(get("/api/v1/me/enquiries/sent").header("Authorization", account.bearer()))
        .andExpect(jsonPath("$.totalItems").value(1));
  }

  // ------------------------------------------------------------------ signed in

  @Test
  void signedInBuyerIgnoresBodyPhoneAndOtp() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster);
    String other = freshPhone();
    enquire(a, buyer, anon(other, Ulid.generate(), "123456") + "")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.buyerPhone").doesNotExist());
    assertThat(
            jdbc.queryForObject(
                "select buyer_phone from enquiries where property_id = ?",
                String.class,
                propertyId(a)))
        .isEqualTo(buyer.phone());
    assertThat(count("select count(*) from leads where contact_phone = ?", other)).isZero();
  }

  @Test
  void signedInWithoutPhoneOrBlockedIsRejected() throws Exception {
    String a = listing(user());
    Caller noPhone = user(null);
    enquire(a, noPhone, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PHONE_REQUIRED"));
    Caller blocked = user();
    jdbc.update("update users set status = 'BLOCKED' where id = ?", blocked.id());
    enquire(a, blocked, "{}").andExpect(status().isUnauthorized());
  }

  // ------------------------------------------------------------------ 24 h rule

  @Test
  void repeatWindowBoundaryWithFixedClock() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster);
    String b = listing(poster);
    enquire(a, buyer, "{}").andExpect(status().isCreated());

    CLOCK.advance(Duration.ofHours(24).minusSeconds(10));
    enquire(a, buyer, "{}")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("ENQUIRY_TOO_SOON"))
        .andExpect(header().string("Retry-After", "10"));
    // another listing of the same poster is allowed meanwhile
    enquire(b, buyer, "{}").andExpect(status().isCreated());

    CLOCK.advance(Duration.ofSeconds(10)); // exactly 24 h after the first enquiry
    enquire(a, buyer, "{}").andExpect(status().isCreated());
    assertThat(count("select count(*) from enquiries where property_id = ?", propertyId(a)))
        .isEqualTo(2);
  }

  // ------------------------------------------------------------------ lead upsert

  @Test
  void leadUpsertKeepsOneLeadAndTracksActivity() throws Exception {
    Caller poster = user();
    Caller otherPoster = user();
    Caller buyer = user();
    String a = listing(poster);
    String b = listing(poster);
    String c = listing(otherPoster);

    enquire(a, buyer, "{\"name\":\"First Name\",\"message\":\"one\"}")
        .andExpect(status().isCreated());
    Map<String, Object> lead = liveLead(poster.id(), buyer.phone());
    Instant first = CLOCK.instant();
    assertThat(((LocalDateTime) lead.get("last_activity_at")).toInstant(ZoneOffset.UTC))
        .isEqualTo(first);

    CLOCK.advance(Duration.ofHours(1));
    enquire(b, buyer, "{\"name\":\"Second Name\",\"message\":\"two\"}")
        .andExpect(status().isCreated());
    CLOCK.advance(Duration.ofHours(25));
    enquire(a, buyer, "{\"message\":\"three\"}").andExpect(status().isCreated());

    Map<String, Object> same = liveLead(poster.id(), buyer.phone());
    assertThat(same.get("id").toString()).isEqualTo(lead.get("id").toString());
    // name kept from the first enquiry; property a listed once
    assertThat(same.get("contact_name")).isEqualTo("First Name");
    assertThat(json.readTree(same.get("interested_property_ids").toString()).toString())
        .isEqualTo("[" + propertyId(a) + "," + propertyId(b) + "]");
    assertThat(((LocalDateTime) same.get("last_activity_at")).toInstant(ZoneOffset.UTC))
        .isEqualTo(CLOCK.instant());
    assertThat(
            jdbc.queryForList(
                "select body from lead_activities where lead_id = ? and type = 'NOTE'"
                    + " order by id",
                String.class,
                lead.get("id")))
        .containsExactly("one", "two", "three");
    assertThat(
            jdbc.queryForObject(
                "select count(distinct lead_id) from enquiries where buyer_phone = ?"
                    + " and poster_user_id = ?",
                Long.class,
                buyer.phone(),
                poster.id()))
        .isEqualTo(1);

    // a different poster gets their own lead for the same phone
    enquire(c, buyer, "{}").andExpect(status().isCreated());
    Map<String, Object> otherLead = liveLead(otherPoster.id(), buyer.phone());
    assertThat(otherLead.get("id").toString()).isNotEqualTo(lead.get("id").toString());
    assertThat(json.readTree(otherLead.get("interested_property_ids").toString()).toString())
        .isEqualTo("[" + propertyId(c) + "]");
  }

  @Test
  void archivedLeadIsNotReusedByANewEnquiry() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster);
    String b = listing(poster);
    enquire(a, buyer, "{}").andExpect(status().isCreated());
    Object archivedId = liveLead(poster.id(), buyer.phone()).get("id");
    jdbc.update("update leads set deleted_at = now(6) where id = ?", archivedId);

    enquire(b, buyer, "{}").andExpect(status().isCreated());
    Map<String, Object> fresh = liveLead(poster.id(), buyer.phone());
    assertThat(fresh.get("id").toString()).isNotEqualTo(archivedId.toString());
    assertThat(fresh.get("stage")).isEqualTo("NEW");
    assertThat(json.readTree(fresh.get("interested_property_ids").toString()).toString())
        .isEqualTo("[" + propertyId(b) + "]");
    assertThat(count("select count(*) from leads where owner_user_id = ?", poster.id()))
        .isEqualTo(2);
    // the archived lead's history is untouched
    assertThat(count("select count(*) from lead_activities where lead_id = ?", archivedId))
        .isEqualTo(1);
  }

  @Test
  void enquiryCarriesTheListingCity() throws Exception {
    Caller poster = user();
    String a = listing(poster);
    enquire(a, user(), "{}").andExpect(status().isCreated());
    assertThat(
            jdbc.queryForObject(
                "select e.city_id = p.city_id from enquiries e, properties p"
                    + " where e.property_id = p.id and p.public_id = ?",
                Boolean.class,
                a))
        .isTrue();
  }

  // ------------------------------------------------------------------ rate limits

  @Test
  void perIpLimitReturnsRateLimitedWithRetryAfter() throws Exception {
    Caller buyer = user();
    String sameIp = ip();
    String missing = Ulid.generate();
    for (int i = 0; i < 30; i++) {
      enquire(missing, buyer, "{}", sameIp).andExpect(status().isNotFound());
    }
    enquire(missing, buyer, "{}", sameIp)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(header().exists("Retry-After"));
  }

  @Test
  void perPhoneLimitReturnsRateLimitedWithRetryAfter() throws Exception {
    Caller buyer = user();
    String a = listing(user());
    enquire(a, buyer, "{}").andExpect(status().isCreated());
    for (int i = 0; i < 9; i++) {
      enquire(a, buyer, "{}")
          .andExpect(status().isTooManyRequests())
          .andExpect(jsonPath("$.code").value("ENQUIRY_TOO_SOON"));
    }
    enquire(a, buyer, "{}")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(header().exists("Retry-After"));
  }

  // ------------------------------------------------------------------ inbox / sent

  @Test
  void responseAndInboxFieldsMatchTheContract() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster);
    JsonNode created =
        read(
            enquire(
                    a,
                    buyer,
                    "{\"name\":\"  Riya  \",\"message\":\"Hello\",\"channel\":\"WHATSAPP_CLICK\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.property.id").value(a))
                .andExpect(jsonPath("$.buyerName").value("Riya"))
                .andExpect(jsonPath("$.buyerPhone").doesNotExist())
                .andExpect(jsonPath("$.message").value("Hello"))
                .andExpect(jsonPath("$.channel").value("WHATSAPP_CLICK"))
                .andExpect(jsonPath("$.createdAt").value(CLOCK.instant().toString())));
    assertThat(created.get("id").asText()).matches("^[0-9A-HJKMNP-TV-Z]{26}$");
    assertThat(created.has("leadId")).isFalse();

    mvc.perform(get("/api/v1/me/enquiries/received").header("Authorization", poster.bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(created.get("id").asText()))
        .andExpect(jsonPath("$.items[0].buyerPhone").value(buyer.phone()))
        .andExpect(jsonPath("$.page").value(0));
    mvc.perform(get("/api/v1/me/enquiries/sent").header("Authorization", buyer.bearer()))
        .andExpect(jsonPath("$.items[0].id").value(created.get("id").asText()))
        .andExpect(jsonPath("$.items[0].buyerPhone").doesNotExist());

    // a deleted listing leaves the enquiry with no property
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", a);
    mvc.perform(get("/api/v1/me/enquiries/received").header("Authorization", poster.bearer()))
        .andExpect(jsonPath("$.items[0].id").value(created.get("id").asText()))
        .andExpect(jsonPath("$.items[0].property").doesNotExist());
  }

  @Test
  void inboxPagingBoundsAndAuthentication() throws Exception {
    Caller user = user();
    for (String path : List.of("/api/v1/me/enquiries/received", "/api/v1/me/enquiries/sent")) {
      mvc.perform(get(path)).andExpect(status().isUnauthorized());
      for (String q : List.of("size=51", "size=0", "page=-1", "size=abc")) {
        mvc.perform(get(path + "?" + q).header("Authorization", user.bearer()))
            .andExpect(status().isBadRequest());
      }
      mvc.perform(get(path + "?size=50&page=3").header("Authorization", user.bearer()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.items.length()").value(0));
    }
  }

  // ------------------------------------------------------------------ event

  @Test
  void enquiryCreatedIsPublishedAfterCommitOnly() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster);
    String b = listing(poster);

    enquire(a, buyer, "{}").andExpect(status().isCreated());
    enquire(b, buyer, "{}").andExpect(status().isCreated());
    List<EnquiryCreated> mine =
        EventProbe.COMMITTED.stream().filter(e -> e.posterUserId() == poster.id()).toList();
    assertThat(mine).hasSize(2);
    assertThat(mine.get(0).propertyPublicId()).isEqualTo(a);
    assertThat(mine.get(0).newLead()).isTrue();
    assertThat(mine.get(1).newLead()).isFalse();
    assertThat(mine.get(0).leadId()).isEqualTo(mine.get(1).leadId());
    assertThat(mine.get(0).buyerUserId()).isEqualTo(buyer.id());
    assertThat(mine.get(0).cityId())
        .isEqualTo(
            jdbc.queryForObject(
                "select city_id from properties where public_id = ?", Long.class, a));

    String c = listing(poster);
    EventProbe.failBeforeCommitFor = c;
    try {
      assertThatThrownBy(() ->
              enquiryService.create(
                  buyer.publicId(),
                  c,
                  new EnquiryCommand(null, null, null, null, "rolled back", null),
                  ip()))
          .isInstanceOf(IllegalStateException.class);
    } finally {
      EventProbe.failBeforeCommitFor = null;
    }
    assertThat(EventProbe.COMMITTED).noneMatch(e -> e.propertyPublicId().equals(c));
    assertThat(count("select count(*) from enquiries where property_id = ?", propertyId(c)))
        .isZero();
    assertThat(
            json.readTree(
                    liveLead(poster.id(), buyer.phone()).get("interested_property_ids").toString())
                .toString())
        .doesNotContain(String.valueOf(propertyId(c)));
  }
}
