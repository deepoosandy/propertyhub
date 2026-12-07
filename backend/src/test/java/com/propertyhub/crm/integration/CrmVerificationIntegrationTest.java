package com.propertyhub.crm.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.DailySummaryService;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA verification of T-012 (/crm pipeline) against REQ-003 r1-8 and REQ-004 r3, with a clock the
 * tests move (IST day boundaries, reminder visibility, 08:00 summary).
 */
@Testcontainers(disabledWithoutDocker = true)
class CrmVerificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_977_700_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();
  private static final String CRM = "/api/v1/crm";
  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
  private static final String UNKNOWN_ID = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

  /** A Wednesday about a week ahead (listings fixtures stay valid; week = Mon..Sun). */
  private static final LocalDate WED =
      LocalDate.now(IST).plusDays(7).with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY));

  private static final MutableClock CLOCK = new MutableClock(ist(WED, 10, 0));

  @TestBean(name = "clock", methodName = "mutableClock")
  private Clock clock;

  static Clock mutableClock() {
    return CLOCK;
  }

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private DailySummaryService dailySummary;

  static final class MutableClock extends Clock {
    private volatile Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void set(Instant instant) {
      now = instant;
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

  private record Caller(long id, String publicId, String phone, List<String> roles) {}

  private record City(long id, String slug) {}

  @BeforeEach
  void resetClock() {
    CLOCK.set(ist(WED, 10, 0));
  }

  // ------------------------------------------------------------------ fixtures

  private static Instant ist(LocalDate day, int hour, int minute) {
    return day.atTime(LocalTime.of(hour, minute)).atZone(IST).toInstant();
  }

  private static String in(Duration d) {
    return CLOCK.instant().plus(d).toString();
  }

  private static String phone10() {
    return Long.toString(PHONES.incrementAndGet());
  }

  private Caller user(String brokerStatus, boolean brokerProfile, City... cities) {
    String publicId = Ulid.generate();
    String phone = "+91" + phone10();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'QA Broker', now(6), now(6))",
        publicId,
        phone);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    List<String> roles = new ArrayList<>(List.of("USER"));
    if (brokerStatus != null) {
      jdbc.update("insert into user_roles (user_id, role) values (?, 'BROKER')", id);
      roles.add("BROKER");
      if (brokerProfile) {
        StringBuilder ids = new StringBuilder("[");
        for (int i = 0; i < cities.length; i++) {
          ids.append(i == 0 ? "" : ",").append(cities[i].id());
        }
        jdbc.update(
            "insert into broker_profiles (user_id, operating_city_ids, verification_status,"
                + " created_at, updated_at) values (?, ?, ?, now(6), now(6))",
            id,
            ids.append("]").toString(),
            brokerStatus);
      }
    }
    return new Caller(id, publicId, phone, roles);
  }

  private Caller broker(City... cities) {
    return user("VERIFIED", true, cities);
  }

  private City city() {
    String slug = "crm-qa-" + SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "QA " + slug,
        slug);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    return new City(
        jdbc.queryForObject("select id from cities where slug = ?", Long.class, slug), slug);
  }

  private String listing(Caller poster, City city) throws Exception {
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"QA test flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(city.slug());
    String id =
        read(call(post("/api/v1/properties").content(body), poster).andExpect(status().isCreated()))
            .get("id")
            .asText();
    jdbc.update(
        "update properties set status = 'ACTIVE', published_at = now(6),"
            + " expires_at = now(6) + interval 90 day where public_id = ?",
        id);
    return id;
  }

  private ResultActions call(MockHttpServletRequestBuilder request, Caller c) throws Exception {
    request.contentType(MediaType.APPLICATION_JSON);
    if (c != null) {
      request.header("Authorization", "Bearer " + tokens.issue(c.publicId(), c.roles()).value());
    }
    return mvc.perform(request);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private JsonNode ok(MockHttpServletRequestBuilder request, Caller c) throws Exception {
    return read(call(request, c).andExpect(status().is2xxSuccessful()));
  }

  private String manualLead(Caller broker, City city, String name, String phone) throws Exception {
    return ok(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"%s\",\"contactPhone\":\"%s\",\"city\":\"%s\"}"
                        .formatted(name, phone, city.slug())),
            broker)
        .get("id")
        .asText();
  }

  private JsonNode lead(Caller broker, String leadId) throws Exception {
    return ok(get(CRM + "/leads/" + leadId), broker);
  }

  private ResultActions patchLead(Caller broker, String leadId, String fields) throws Exception {
    int version = lead(broker, leadId).get("version").asInt();
    return call(
        patch(CRM + "/leads/" + leadId)
            .content("{\"version\":%d%s}".formatted(version, fields.isEmpty() ? "" : "," + fields)),
        broker);
  }

  private String stage(Caller broker, String leadId) throws Exception {
    return lead(broker, leadId).get("stage").asText();
  }

  private long stageChanges(Caller broker, String leadId) throws Exception {
    JsonNode page = ok(get(CRM + "/leads/" + leadId + "/activities?size=50"), broker);
    long n = 0;
    for (JsonNode a : page.get("items")) {
      if ("STAGE_CHANGE".equals(a.get("type").asText())) {
        n++;
      }
    }
    return n;
  }

  private String followUp(Caller broker, String leadId, Instant due) throws Exception {
    return ok(
            post(CRM + "/leads/" + leadId + "/follow-ups")
                .content("{\"dueAt\":\"%s\",\"note\":\"Call\"}".formatted(due)),
            broker)
        .get("id")
        .asText();
  }

  private String visit(Caller broker, String leadId, Instant at) throws Exception {
    return ok(
            post(CRM + "/leads/" + leadId + "/site-visits")
                .content("{\"scheduledAt\":\"%s\"}".formatted(at)),
            broker)
        .get("id")
        .asText();
  }

  private Instant reminderAt(String followUpId) {
    List<Timestamp> at =
        jdbc.queryForList(
            "select scheduled_at from notifications where channel = 'IN_APP' and target_type = 'FOLLOW_UP'"
                + " and target_public_id = ?",
            Timestamp.class,
            followUpId);
    assertThat(at).hasSizeLessThanOrEqualTo(1);
    return at.isEmpty() ? null : at.getFirst().toInstant();
  }

  private Instant nextFollowUp(Caller broker, String leadId) throws Exception {
    JsonNode lead = lead(broker, leadId);
    return lead.has("nextFollowUpAt") ? Instant.parse(lead.get("nextFollowUpAt").asText()) : null;
  }

  private static List<String> ids(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.get("items").forEach(n -> ids.add(n.get("id").asText()));
    return ids;
  }

  private int summaries(Caller broker) {
    return jdbc.queryForObject(
        "select count(*) from notifications where user_id = ? and template_code = 'DAILY_SUMMARY'"
            + " and channel = 'IN_APP'",
        Integer.class,
        broker.id());
  }

  /** Every /crm endpoint, with syntactically valid bodies and ids. */
  private List<MockHttpServletRequestBuilder> allEndpoints() {
    String due = in(Duration.ofDays(1));
    String lead = CRM + "/leads/" + UNKNOWN_ID;
    return List.of(
        get(CRM + "/leads"),
        post(CRM + "/leads")
            .content("{\"contactName\":\"A\",\"contactPhone\":\"9876500000\",\"city\":\"x\"}"),
        get(lead),
        patch(lead).content("{\"version\":0}"),
        post(lead + "/archive"),
        post(lead + "/unarchive"),
        get(lead + "/activities"),
        post(lead + "/activities").content("{\"type\":\"CALL\"}"),
        post(lead + "/follow-ups").content("{\"dueAt\":\"%s\"}".formatted(due)),
        patch(CRM + "/follow-ups/" + UNKNOWN_ID).content("{\"status\":\"DONE\"}"),
        post(lead + "/site-visits").content("{\"scheduledAt\":\"%s\"}".formatted(due)),
        get(CRM + "/site-visits").param("from", in(Duration.ZERO)).param("to", due),
        patch(CRM + "/site-visits/" + UNKNOWN_ID).content("{\"status\":\"NO_SHOW\"}"),
        get(CRM + "/dashboard"));
  }

  // ------------------------------------------------------------------ access (REQ-003 r1)

  @Test
  void accessFollowsCurrentVerificationOnEveryEndpoint() throws Exception {
    City city = city();
    for (MockHttpServletRequestBuilder r : allEndpoints()) {
      call(r, null).andExpect(status().isUnauthorized());
    }
    Caller owner = user(null, false);
    for (MockHttpServletRequestBuilder r : allEndpoints()) {
      call(r, owner)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("CRM_ACCESS_DENIED"));
    }
    for (String s : List.of("UNVERIFIED", "PENDING", "REJECTED")) {
      Caller unverified = user(s, true, city);
      for (MockHttpServletRequestBuilder r : allEndpoints()) {
        call(r, unverified)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("CRM_BROKER_NOT_VERIFIED"))
            .andExpect(jsonPath("$.verificationStatus").value(s));
      }
    }
    Caller noProfile = user("VERIFIED", false);
    call(get(CRM + "/dashboard"), noProfile)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_BROKER_NOT_VERIFIED"))
        .andExpect(jsonPath("$.verificationStatus").value("UNVERIFIED"));

    // Verified → 200; losing verification (DB, same token claims) takes the CRM away at once.
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Mid Way", phone10());
    call(get(CRM + "/dashboard"), broker).andExpect(status().isOk());
    jdbc.update(
        "update broker_profiles set verification_status = 'REJECTED' where user_id = ?",
        broker.id());
    call(get(CRM + "/leads/" + leadId), broker)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_BROKER_NOT_VERIFIED"))
        .andExpect(jsonPath("$.verificationStatus").value("REJECTED"));
    jdbc.update(
        "update broker_profiles set verification_status = 'VERIFIED' where user_id = ?",
        broker.id());
    call(get(CRM + "/leads/" + leadId), broker).andExpect(status().isOk());
    // The BROKER role removed in the DB: the token still says BROKER, the CRM says no.
    jdbc.update("delete from user_roles where user_id = ? and role = 'BROKER'", broker.id());
    call(get(CRM + "/leads"), broker)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_ACCESS_DENIED"));
  }

  @Test
  void otherBrokersLeadsFollowUpsAndVisitsAre404Everywhere() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller other = broker(city);
    String leadId = manualLead(broker, city, "Mine Only", phone10());
    String followUpId = followUp(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
    String visitId = visit(broker, leadId, CLOCK.instant().plus(Duration.ofDays(2)));
    String lead = CRM + "/leads/" + leadId;
    String due = in(Duration.ofDays(1));

    List<MockHttpServletRequestBuilder> leadCalls =
        List.of(
            get(lead),
            patch(lead).content("{\"version\":0,\"stage\":\"WON\"}"),
            post(lead + "/archive"),
            post(lead + "/unarchive"),
            get(lead + "/activities"),
            post(lead + "/activities").content("{\"type\":\"NOTE\",\"body\":\"x\"}"),
            post(lead + "/follow-ups").content("{\"dueAt\":\"%s\"}".formatted(due)),
            post(lead + "/site-visits").content("{\"scheduledAt\":\"%s\"}".formatted(due)));
    for (MockHttpServletRequestBuilder r : leadCalls) {
      call(r, other)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("LEAD_NOT_FOUND"));
    }
    for (String body : List.of("{\"status\":\"DONE\"}", "{\"dueAt\":\"%s\"}".formatted(due))) {
      call(patch(CRM + "/follow-ups/" + followUpId).content(body), other)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("FOLLOW_UP_NOT_FOUND"));
    }
    for (String body :
        List.of("{\"status\":\"CANCELLED\"}", "{\"scheduledAt\":\"%s\"}".formatted(due))) {
      call(patch(CRM + "/site-visits/" + visitId).content(body), other)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("SITE_VISIT_NOT_FOUND"));
    }
    assertThat(ok(get(CRM + "/leads"), other).get("totalItems").asLong()).isZero();
    assertThat(
            ok(
                    get(CRM + "/site-visits")
                        .param("from", in(Duration.ZERO))
                        .param("to", in(Duration.ofDays(10))),
                    other)
                .size())
        .isZero();
    assertThat(ok(get(CRM + "/dashboard"), other).get("visitsThisWeek").asLong()).isZero();

    // Nothing changed for the owner.
    JsonNode mine = lead(broker, leadId);
    assertThat(mine.get("archived").asBoolean()).isFalse();
    assertThat(mine.get("stage").asText()).isEqualTo("SITE_VISIT_SCHEDULED");
    assertThat(mine.get("followUps").get(0).get("status").asText()).isEqualTo("PENDING");
    assertThat(mine.get("siteVisits").get(0).get("status").asText()).isEqualTo("SCHEDULED");
  }

  // ------------------------------------------------------------------ manual leads (r2, r8)

  @Test
  void manualLeadDuplicatesPhoneFormatsAndCities() throws Exception {
    City served = city();
    City second = city();
    City notServed = city();
    Caller broker = broker(served, second);
    Caller other = broker(served);
    String phone = phone10();
    JsonNode created =
        ok(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"Format\",\"contactPhone\":\"%s\",\"city\":\"%s\"}"
                        .formatted(phone, served.slug())),
            broker);
    String first = created.get("id").asText();
    assertThat(created.get("contactPhone").asText()).isEqualTo("+91" + phone);
    assertThat(created.get("source").asText()).isEqualTo("MANUAL");
    assertThat(created.get("stage").asText()).isEqualTo("NEW");
    assertThat(created.get("city").get("slug").asText()).isEqualTo(served.slug());

    String formatted = phone.substring(0, 5) + " " + phone.substring(5);
    for (String variant :
        List.of(
            "+91" + phone,
            "+91 " + formatted,
            "91" + phone,
            "0" + phone,
            phone.substring(0, 5) + "-" + phone.substring(5))) {
      call(
              post(CRM + "/leads")
                  .content(
                      "{\"contactName\":\"Dup\",\"contactPhone\":\"%s\",\"city\":\"%s\"}"
                          .formatted(variant, second.slug())),
              broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("LEAD_DUPLICATE"))
          .andExpect(jsonPath("$.leadId").value(first));
    }
    // The rule is per broker: another broker may hold a lead for the same phone.
    manualLead(other, served, "Other Broker", phone);

    call(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"Bad\",\"contactPhone\":\"12345\",\"city\":\"%s\"}"
                        .formatted(served.slug())),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PHONE"));
    call(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"X\",\"contactPhone\":\"%s\",\"city\":\"no-such-city\"}"
                        .formatted(phone10())),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
    call(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"X\",\"contactPhone\":\"%s\",\"city\":\"%s\"}"
                        .formatted(phone10(), notServed.slug())),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CITY_NOT_SERVED"));
    call(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"X\",\"contactPhone\":\"%s\",\"city\":\"%s\",\"source\":\"ENQUIRY\"}"
                        .formatted(phone10(), served.slug())),
            broker)
        .andExpect(status().isBadRequest());

    // Edit: phone to another live lead's phone (any format) → 409; city must be served.
    String secondPhone = phone10();
    String secondLead = manualLead(broker, second, "Second", secondPhone);
    patchLead(broker, secondLead, "\"contactPhone\":\"0%s\"".formatted(phone))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LEAD_DUPLICATE"))
        .andExpect(jsonPath("$.leadId").value(first));
    patchLead(broker, secondLead, "\"city\":\"%s\"".formatted(notServed.slug()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CITY_NOT_SERVED"));
    JsonNode moved =
        read(
            patchLead(broker, secondLead, "\"city\":\"%s\"".formatted(served.slug()))
                .andExpect(status().isOk()));
    assertThat(moved.get("city").get("slug").asText()).isEqualTo(served.slug());
    String newPhone = phone10();
    JsonNode edited =
        read(
            patchLead(broker, secondLead, "\"contactPhone\":\"+91 %s\"".formatted(newPhone))
                .andExpect(status().isOk()));
    assertThat(edited.get("contactPhone").asText()).isEqualTo("+91" + newPhone);
    // The old phone is free again.
    manualLead(broker, second, "Reuse", secondPhone);
    // Phone of an archived lead is free for an edit too.
    call(post(CRM + "/leads/" + first + "/archive"), broker).andExpect(status().isNoContent());
    patchLead(broker, secondLead, "\"contactPhone\":\"%s\"".formatted(phone))
        .andExpect(status().isOk());
  }

  // ------------------------------------------------------------------ archive (r7)

  @Test
  void archivedLeadLeavesListsAndANewEnquiryStartsAFreshLead() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller buyer = user(null, false);
    String listingId = listing(broker, city);
    String buyerPhone = buyer.phone().substring(3);
    String leadId = manualLead(broker, city, "Archive Me", buyerPhone);
    String followUpId = followUp(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
    String visitId = visit(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
    assertThat(reminderAt(followUpId)).isNotNull();

    call(post(CRM + "/leads/" + leadId + "/archive"), broker).andExpect(status().isNoContent());
    call(post(CRM + "/leads/" + leadId + "/archive"), broker).andExpect(status().isNoContent());

    assertThat(ok(get(CRM + "/leads"), broker).get("totalItems").asLong()).isZero();
    assertThat(ok(get(CRM + "/leads?q=archive"), broker).get("totalItems").asLong()).isZero();
    assertThat(
            ok(get(CRM + "/leads?stage=SITE_VISIT_SCHEDULED"), broker).get("totalItems").asLong())
        .isZero();
    assertThat(ids(ok(get(CRM + "/leads?archived=true"), broker))).containsExactly(leadId);
    JsonNode dash = ok(get(CRM + "/dashboard"), broker);
    assertThat(dash.get("newLeads").asLong()).isZero();
    assertThat(dash.get("visitsThisWeek").asLong()).isZero();
    assertThat(dash.get("stageCounts").get("SITE_VISIT_SCHEDULED").asLong()).isZero();

    JsonNode archived = lead(broker, leadId);
    assertThat(archived.get("archived").asBoolean()).isTrue();
    assertThat(archived.has("nextFollowUpAt")).isFalse();
    assertThat(archived.get("followUps").get(0).get("status").asText()).isEqualTo("CANCELLED");
    assertThat(archived.get("siteVisits").get(0).get("status").asText()).isEqualTo("CANCELLED");
    assertThat(archived.get("activities").size()).isPositive();
    assertThat(reminderAt(followUpId)).isNull();

    String lead = CRM + "/leads/" + leadId;
    String due = in(Duration.ofDays(1));
    for (MockHttpServletRequestBuilder r :
        List.of(
            post(lead + "/activities").content("{\"type\":\"CALL\"}"),
            post(lead + "/follow-ups").content("{\"dueAt\":\"%s\"}".formatted(due)),
            post(lead + "/site-visits").content("{\"scheduledAt\":\"%s\"}".formatted(due)),
            patch(lead).content("{\"version\":0,\"notes\":\"x\"}"))) {
      call(r, broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("LEAD_ARCHIVED"));
    }
    call(patch(CRM + "/follow-ups/" + followUpId).content("{\"status\":\"DONE\"}"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("FOLLOW_UP_CLOSED"));
    call(patch(CRM + "/site-visits/" + visitId).content("{\"status\":\"COMPLETED\"}"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SITE_VISIT_CLOSED"));

    // A new enquiry from the same phone starts a fresh lead.
    call(
            post("/api/v1/properties/" + listingId + "/enquiries")
                .content("{\"name\":\"Back Again\",\"message\":\"Still available?\"}")
                .with(r -> {
                  r.setRemoteAddr("10.77.0." + (SEQ.incrementAndGet() % 250 + 1));
                  return r;
                }),
            buyer)
        .andExpect(status().isCreated());
    JsonNode live = ok(get(CRM + "/leads"), broker);
    assertThat(live.get("totalItems").asLong()).isEqualTo(1);
    JsonNode fresh = live.get("items").get(0);
    assertThat(fresh.get("id").asText()).isNotEqualTo(leadId);
    assertThat(fresh.get("source").asText()).isEqualTo("ENQUIRY");
    assertThat(fresh.get("stage").asText()).isEqualTo("NEW");
    assertThat(fresh.get("city").get("slug").asText()).isEqualTo(city.slug());
    // The archived lead kept its history and gained nothing.
    assertThat(lead(broker, leadId).get("enquiries").size()).isZero();
  }

  // ------------------------------------------------------------------ stages (r4, r6)

  @Test
  void anyStageMoveIsAllowedAndLoggedAndLostNeedsAValidReason() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Stages", phone10());
    String[] path = {
      "CONTACTED",
      "NEGOTIATION",
      "WON",
      "NEW",
      "SITE_VISIT_SCHEDULED",
      "CONTACTED",
      "WON",
      "NEGOTIATION"
    };
    long expected = 0;
    for (String to : path) {
      patchLead(broker, leadId, "\"stage\":\"%s\"".formatted(to)).andExpect(status().isOk());
      expected++;
      assertThat(stage(broker, leadId)).isEqualTo(to);
      assertThat(stageChanges(broker, leadId)).isEqualTo(expected);
    }
    JsonNode latest = ok(get(CRM + "/leads/" + leadId + "/activities?size=1"), broker);
    assertThat(latest.get("items").get(0).get("fromStage").asText()).isEqualTo("WON");
    assertThat(latest.get("items").get(0).get("toStage").asText()).isEqualTo("NEGOTIATION");

    // Same stage again: no new entry.
    patchLead(broker, leadId, "\"stage\":\"NEGOTIATION\"").andExpect(status().isOk());
    assertThat(stageChanges(broker, leadId)).isEqualTo(expected);

    patchLead(broker, leadId, "\"stage\":\"LOST\"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("LOST_REASON_REQUIRED"));
    patchLead(broker, leadId, "\"stage\":\"LOST\",\"lostReason\":\"  \"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("LOST_REASON_REQUIRED"));
    patchLead(broker, leadId, "\"stage\":\"LOST\",\"lostReason\":\"Budget mismatch\"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_LOST_REASON"));
    patchLead(broker, leadId, "\"stage\":\"WON\",\"lostReason\":\"OTHER\"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    patchLead(broker, leadId, "\"lostNote\":\"why\"")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    assertThat(stage(broker, leadId)).isEqualTo("NEGOTIATION");
    assertThat(stageChanges(broker, leadId)).isEqualTo(expected);

    for (String reason :
        List.of(
            "BUDGET_MISMATCH",
            "BOUGHT_ELSEWHERE",
            "NOT_INTERESTED",
            "NOT_REACHABLE",
            "LOCATION_MISMATCH",
            "OTHER")) {
      JsonNode lost =
          read(
              patchLead(
                      broker, leadId, "\"stage\":\"LOST\",\"lostReason\":\"%s\"".formatted(reason))
                  .andExpect(status().isOk()));
      assertThat(lost.get("lostReason").asText()).isEqualTo(reason);
      patchLead(broker, leadId, "\"stage\":\"NEW\"").andExpect(status().isOk());
    }
    JsonNode lost =
        read(
            patchLead(
                    broker,
                    leadId,
                    "\"stage\":\"LOST\",\"lostReason\":\"OTHER\",\"lostNote\":\" Moved city \"")
                .andExpect(status().isOk()));
    assertThat(lost.get("lostNote").asText()).isEqualTo("Moved city");
    JsonNode lostEntry =
        ok(get(CRM + "/leads/" + leadId + "/activities?size=1"), broker).get("items").get(0);
    assertThat(lostEntry.get("toStage").asText()).isEqualTo("LOST");
    assertThat(lostEntry.get("lostReason").asText()).isEqualTo("OTHER");
    // Reopen from LOST clears reason and note.
    JsonNode reopened =
        read(patchLead(broker, leadId, "\"stage\":\"WON\"").andExpect(status().isOk()));
    assertThat(reopened.has("lostReason")).isFalse();
    assertThat(reopened.has("lostNote")).isFalse();
    assertThat(lead(broker, leadId).has("lostReason")).isFalse();
  }

  @Test
  void versionConflictsAndBookkeepingDoesNotStaleTheVersion() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Versions", phone10());
    int v0 = lead(broker, leadId).get("version").asInt();
    // Notes and follow-ups are bookkeeping: the broker's version stays valid.
    ok(post(CRM + "/leads/" + leadId + "/activities").content("{\"type\":\"CALL\"}"), broker);
    followUp(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
    JsonNode v1 =
        ok(
            patch(CRM + "/leads/" + leadId)
                .content("{\"version\":%d,\"notes\":\"Prefers mornings\"}".formatted(v0)),
            broker);
    assertThat(v1.get("version").asInt()).isGreaterThan(v0);
    call(
            patch(CRM + "/leads/" + leadId)
                .content("{\"version\":%d,\"stage\":\"WON\"}".formatted(v0)),
            broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    call(patch(CRM + "/leads/" + leadId).content("{\"stage\":\"WON\"}"), broker)
        .andExpect(status().isBadRequest());
    // The auto stage move of a site visit changes the lead: the old version is stale after it.
    int v2 = lead(broker, leadId).get("version").asInt();
    visit(broker, leadId, CLOCK.instant().plus(Duration.ofDays(2)));
    call(
            patch(CRM + "/leads/" + leadId)
                .content("{\"version\":%d,\"stage\":\"WON\"}".formatted(v2)),
            broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    assertThat(stage(broker, leadId)).isEqualTo("SITE_VISIT_SCHEDULED");
  }

  // ------------------------------------------------------------------ site visits (r5)

  @Test
  void siteVisitMovesOnlyNewOrContactedLeads() throws Exception {
    City city = city();
    Caller broker = broker(city);
    for (String start :
        List.of("NEW", "CONTACTED", "SITE_VISIT_SCHEDULED", "NEGOTIATION", "WON", "LOST")) {
      String leadId = manualLead(broker, city, "Visit " + start, phone10());
      if (!start.equals("NEW")) {
        String extra = start.equals("LOST") ? ",\"lostReason\":\"NOT_REACHABLE\"" : "";
        patchLead(broker, leadId, "\"stage\":\"%s\"%s".formatted(start, extra))
            .andExpect(status().isOk());
      }
      long before = stageChanges(broker, leadId);
      visit(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
      boolean moves = start.equals("NEW") || start.equals("CONTACTED");
      assertThat(stage(broker, leadId)).as(start).isEqualTo(moves ? "SITE_VISIT_SCHEDULED" : start);
      assertThat(stageChanges(broker, leadId)).as(start).isEqualTo(before + (moves ? 1 : 0));
      if (moves) {
        JsonNode change = null;
        for (JsonNode a : ok(get(CRM + "/leads/" + leadId + "/activities"), broker).get("items")) {
          if ("STAGE_CHANGE".equals(a.get("type").asText())) {
            change = a;
            break;
          }
        }
        assertThat(change.get("fromStage").asText()).isEqualTo(start);
        assertThat(change.get("toStage").asText()).isEqualTo("SITE_VISIT_SCHEDULED");
      }
      if (start.equals("LOST")) {
        assertThat(lead(broker, leadId).get("lostReason").asText()).isEqualTo("NOT_REACHABLE");
      }
    }
  }

  @Test
  void siteVisitUpdatesValidateRatingStatusTimeAndProperty() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller other = broker(city);
    String othersListing = listing(other, city);
    // Fix round 1 rule: anyone's ACTIVE listing may be visited; another poster's non-ACTIVE one
    // not.
    jdbc.update("update properties set status = 'DRAFT' where public_id = ?", othersListing);
    String leadId = manualLead(broker, city, "Rating", phone10());
    String visits = CRM + "/site-visits/";

    String v1 = visit(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
    for (int bad : new int[] {0, 6, -1}) {
      call(
              patch(visits + v1)
                  .content("{\"status\":\"COMPLETED\",\"feedbackRating\":%d}".formatted(bad)),
              broker)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
    call(patch(visits + v1).content("{\"status\":\"NO_SHOW\",\"feedbackRating\":3}"), broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(patch(visits + v1).content("{\"status\":\"SCHEDULED\"}"), broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(
            patch(visits + v1)
                .content(
                    "{\"status\":\"CANCELLED\",\"scheduledAt\":\"%s\"}"
                        .formatted(in(Duration.ofDays(2)))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(patch(visits + v1).content("{}"), broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(
            patch(visits + v1)
                .content("{\"scheduledAt\":\"%s\"}".formatted(in(Duration.ofMinutes(-1)))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("TIME_IN_PAST"));
    JsonNode one =
        ok(patch(visits + v1).content("{\"status\":\"COMPLETED\",\"feedbackRating\":1}"), broker);
    assertThat(one.get("feedbackRating").asInt()).isEqualTo(1);
    String v2 = visit(broker, leadId, CLOCK.instant().plus(Duration.ofDays(1)));
    JsonNode five =
        ok(patch(visits + v2).content("{\"status\":\"COMPLETED\",\"feedbackRating\":5}"), broker);
    assertThat(five.get("feedbackRating").asInt()).isEqualTo(5);

    call(
            post(CRM + "/leads/" + leadId + "/site-visits")
                .content("{\"scheduledAt\":\"%s\"}".formatted(in(Duration.ZERO))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("TIME_IN_PAST"));
    call(
            post(CRM + "/leads/" + leadId + "/site-visits")
                .content(
                    "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\"}"
                        .formatted(in(Duration.ofDays(1)), othersListing)),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
    call(
            post(CRM + "/leads/" + leadId + "/site-visits")
                .content(
                    "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\"}"
                        .formatted(in(Duration.ofDays(1)), UNKNOWN_ID)),
            broker)
        .andExpect(status().isBadRequest())
        // Same answer as a listing that exists but is not allowed: no existence leak.
        .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));

    // Calendar range bounds.
    call(
            get(CRM + "/site-visits")
                .param("from", in(Duration.ZERO))
                .param("to", in(Duration.ofDays(63))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
    call(
            get(CRM + "/site-visits")
                .param("from", in(Duration.ofDays(1)))
                .param("to", in(Duration.ofDays(1))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
    call(get(CRM + "/site-visits").param("from", in(Duration.ZERO)), broker)
        .andExpect(status().isBadRequest());
    JsonNode range =
        ok(
            get(CRM + "/site-visits")
                .param("from", in(Duration.ZERO))
                .param("to", in(Duration.ofDays(62))),
            broker);
    assertThat(range.size()).isEqualTo(2);
  }

  // ------------------------------------------------------------------ follow-ups (REQ-004 r3)

  @Test
  void followUpsKeepNextFollowUpAndTheReminderInStep() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Reminder", phone10());
    Instant t0 = CLOCK.instant();
    Instant d2 = t0.plus(Duration.ofDays(2));
    Instant d1 = t0.plus(Duration.ofDays(1));
    String f2 = followUp(broker, leadId, d2);
    assertThat(nextFollowUp(broker, leadId)).isEqualTo(d2);
    String f1 = followUp(broker, leadId, d1);
    assertThat(nextFollowUp(broker, leadId)).isEqualTo(d1);
    assertThat(reminderAt(f1)).isEqualTo(d1);
    assertThat(reminderAt(f2)).isEqualTo(d2);

    // Reschedule the earliest past the other: next = the other one; the reminder moves.
    Instant d3 = t0.plus(Duration.ofDays(3));
    JsonNode moved =
        ok(patch(CRM + "/follow-ups/" + f1).content("{\"dueAt\":\"%s\"}".formatted(d3)), broker);
    assertThat(Instant.parse(moved.get("dueAt").asText())).isEqualTo(d3);
    assertThat(nextFollowUp(broker, leadId)).isEqualTo(d2);
    assertThat(reminderAt(f1)).isEqualTo(d3);

    // Cancel f2: its reminder goes, next = f1.
    ok(patch(CRM + "/follow-ups/" + f2).content("{\"status\":\"CANCELLED\"}"), broker);
    assertThat(reminderAt(f2)).isNull();
    assertThat(nextFollowUp(broker, leadId)).isEqualTo(d3);
    call(patch(CRM + "/follow-ups/" + f2).content("{\"dueAt\":\"%s\"}".formatted(d3)), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("FOLLOW_UP_CLOSED"));

    // Validation.
    call(
            patch(CRM + "/follow-ups/" + f1)
                .content("{\"status\":\"DONE\",\"dueAt\":\"%s\"}".formatted(d3)),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(patch(CRM + "/follow-ups/" + f1).content("{\"status\":\"PENDING\"}"), broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(patch(CRM + "/follow-ups/" + f1).content("{}"), broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_UPDATE"));
    call(
            patch(CRM + "/follow-ups/" + f1)
                .content("{\"dueAt\":\"%s\"}".formatted(t0.minusSeconds(60))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("TIME_IN_PAST"));
    call(
            post(CRM + "/leads/" + leadId + "/follow-ups")
                .content("{\"dueAt\":\"%s\"}".formatted(t0)),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("TIME_IN_PAST"));

    // The reminder is hidden until due, then shows in the bell with its link.
    JsonNode inbox = ok(get("/api/v1/me/notifications"), broker);
    for (JsonNode n : inbox.get("items")) {
      assertThat(n.path("target").path("type").asText()).isNotEqualTo("FOLLOW_UP");
    }
    CLOCK.set(d3.plusSeconds(30));
    inbox = ok(get("/api/v1/me/notifications"), broker);
    List<String> targets = new ArrayList<>();
    for (JsonNode n : inbox.get("items")) {
      if ("FOLLOW_UP".equals(n.path("target").path("type").asText())) {
        targets.add(n.get("target").get("publicId").asText());
        assertThat(n.get("title").asText()).isEqualTo("Follow-up due");
        assertThat(n.get("body").asText()).contains("Reminder");
      }
    }
    assertThat(targets).containsExactly(f1);
    // Overdue now; completing it keeps the delivered reminder and clears nextFollowUpAt.
    assertThat(ids(ok(get(CRM + "/leads?followUpDue=OVERDUE"), broker))).containsExactly(leadId);
    JsonNode done =
        ok(
            patch(CRM + "/follow-ups/" + f1)
                .content("{\"status\":\"DONE\",\"note\":\"Spoke, will visit\"}"),
            broker);
    assertThat(done.get("status").asText()).isEqualTo("DONE");
    assertThat(done.get("outcomeNote").asText()).isEqualTo("Spoke, will visit");
    assertThat(nextFollowUp(broker, leadId)).isNull();
    assertThat(reminderAt(f1)).isNotNull();
  }

  // ------------------------------------------------------------------ dashboard (IST day)

  @Test
  void dashboardAndDueFiltersFollowTheIstDay() throws Exception {
    City city = city();
    Caller broker = broker(city);
    // An old lead: created 8 days ago (not "new").
    CLOCK.set(ist(WED.minusDays(8), 12, 0));
    manualLead(broker, city, "Old Lead", phone10());

    // Wednesday 23:00 IST = 17:30 UTC; tomorrow 00:30 IST is still Wednesday in UTC.
    CLOCK.set(ist(WED, 23, 0));
    String today = manualLead(broker, city, "Due Today", phone10());
    String tomorrow = manualLead(broker, city, "Due Tomorrow", phone10());
    String overdue = manualLead(broker, city, "Over Due", phone10());
    String visits = manualLead(broker, city, "Visits", phone10());
    String archived = manualLead(broker, city, "Archived", phone10());
    followUp(broker, today, ist(WED, 23, 30));
    followUp(broker, tomorrow, ist(WED.plusDays(1), 0, 30));
    followUp(broker, overdue, ist(WED, 23, 10));
    followUp(broker, archived, ist(WED, 23, 40));
    visit(broker, visits, ist(WED, 23, 45));
    visit(broker, visits, ist(WED.plusDays(1), 1, 0));
    visit(broker, visits, ist(WED.plusDays(5), 10, 0)); // Monday: next week
    String cancelled = visit(broker, visits, ist(WED, 23, 50));
    ok(patch(CRM + "/site-visits/" + cancelled).content("{\"status\":\"CANCELLED\"}"), broker);
    call(post(CRM + "/leads/" + archived + "/archive"), broker).andExpect(status().isNoContent());
    CLOCK.set(ist(WED, 23, 20));

    JsonNode dash = ok(get(CRM + "/dashboard"), broker);
    assertThat(dash.get("newLeads").asLong()).isEqualTo(4);
    assertThat(dash.get("followUpsDueToday").asLong()).isEqualTo(1);
    assertThat(dash.get("overdueFollowUps").asLong()).isEqualTo(1);
    assertThat(dash.get("visitsToday").asLong()).isEqualTo(1);
    assertThat(dash.get("visitsThisWeek").asLong()).isEqualTo(2);
    assertThat(dash.get("activeListings").asLong()).isZero();
    JsonNode stages = dash.get("stageCounts");
    assertThat(stages.size()).isEqualTo(6);
    assertThat(stages.get("NEW").asLong()).isEqualTo(4);
    assertThat(stages.get("SITE_VISIT_SCHEDULED").asLong()).isEqualTo(1);
    assertThat(stages.get("WON").asLong()).isZero();

    assertThat(ids(ok(get(CRM + "/leads?followUpDue=TODAY"), broker))).containsExactly(today);
    assertThat(ids(ok(get(CRM + "/leads?followUpDue=OVERDUE"), broker))).containsExactly(overdue);
    assertThat(ids(ok(get(CRM + "/leads?followUpDue=UPCOMING"), broker))).containsExactly(tomorrow);

    // After IST midnight (still the same UTC day) "tomorrow" becomes today.
    CLOCK.set(ist(WED.plusDays(1), 0, 5));
    dash = ok(get(CRM + "/dashboard"), broker);
    assertThat(dash.get("followUpsDueToday").asLong()).isEqualTo(1);
    assertThat(dash.get("overdueFollowUps").asLong()).isEqualTo(2);
    assertThat(dash.get("visitsToday").asLong()).isEqualTo(1);
    assertThat(dash.get("visitsThisWeek").asLong()).isEqualTo(2);
    assertThat(ids(ok(get(CRM + "/leads?followUpDue=TODAY"), broker))).containsExactly(tomorrow);
  }

  // ------------------------------------------------------------------ daily summary (08:00 IST)

  @Test
  void dailySummaryOncePerBrokerWithWorkTodayEvenWhenRunConcurrently() throws Exception {
    LocalDate day = WED.plusDays(1);
    City city = city();
    Caller both = broker(city);
    Caller visitsOnly = broker(city);
    Caller tomorrowOnly = broker(city);
    Caller cancelledOnly = broker(city);
    Caller lostAccess = broker(city);
    Caller idle = broker(city);

    CLOCK.set(ist(day, 7, 0));
    String a = manualLead(both, city, "Both", phone10());
    followUp(both, a, ist(day, 15, 0));
    followUp(both, a, ist(day, 18, 0));
    visit(both, a, ist(day, 11, 0));
    followUp(both, a, ist(day.plusDays(1), 9, 0)); // tomorrow: not in today's count
    String b = manualLead(visitsOnly, city, "Visits", phone10());
    visit(visitsOnly, b, ist(day, 23, 59));
    String c = manualLead(tomorrowOnly, city, "Tomorrow", phone10());
    followUp(tomorrowOnly, c, ist(day.plusDays(1), 0, 1));
    String d = manualLead(cancelledOnly, city, "Cancelled", phone10());
    String fd = followUp(cancelledOnly, d, ist(day, 12, 0));
    String vd = visit(cancelledOnly, d, ist(day, 13, 0));
    ok(patch(CRM + "/follow-ups/" + fd).content("{\"status\":\"CANCELLED\"}"), cancelledOnly);
    ok(patch(CRM + "/site-visits/" + vd).content("{\"status\":\"CANCELLED\"}"), cancelledOnly);
    String e = manualLead(lostAccess, city, "Lost Access", phone10());
    followUp(lostAccess, e, ist(day, 12, 0));
    jdbc.update(
        "update broker_profiles set verification_status = 'PENDING' where user_id = ?",
        lostAccess.id());

    CLOCK.set(ist(day, 8, 0));
    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      CyclicBarrier start = new CyclicBarrier(3);
      List<Future<Integer>> runs = new ArrayList<>();
      for (int i = 0; i < 3; i++) {
        runs.add(
            pool.submit(() -> {
              start.await();
              return dailySummary.run();
            }));
      }
      for (Future<Integer> f : runs) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }
    dailySummary.run();

    assertThat(summaries(both)).isEqualTo(1);
    assertThat(summaries(visitsOnly)).isEqualTo(1);
    assertThat(summaries(tomorrowOnly)).isZero();
    assertThat(summaries(cancelledOnly)).isZero();
    assertThat(summaries(lostAccess)).isZero();
    assertThat(summaries(idle)).isZero();
    String payload =
        "select payload->>'$.%s' from notifications where channel = 'IN_APP' and user_id = ?"
            + " and template_code = 'DAILY_SUMMARY'";
    assertThat(jdbc.queryForObject(payload.formatted("followUps"), String.class, both.id()))
        .isEqualTo("2");
    assertThat(jdbc.queryForObject(payload.formatted("siteVisits"), String.class, both.id()))
        .isEqualTo("1");
    assertThat(jdbc.queryForObject(payload.formatted("followUps"), String.class, visitsOnly.id()))
        .isEqualTo("0");

    JsonNode inbox = ok(get("/api/v1/me/notifications"), both);
    boolean shown = false;
    for (JsonNode n : inbox.get("items")) {
      if ("Today's plan".equals(n.get("title").asText())) {
        shown = true;
        assertThat(n.get("body").asText()).isEqualTo("2 follow-ups and 1 site visits today");
      }
    }
    assertThat(shown).isTrue();

    // Next day: "tomorrowOnly" now has work today and gets its first; "both" gets its second.
    CLOCK.set(ist(day.plusDays(1), 8, 0));
    dailySummary.run();
    assertThat(summaries(tomorrowOnly)).isEqualTo(1);
    assertThat(summaries(both)).isEqualTo(2);
    assertThat(summaries(visitsOnly)).isEqualTo(1);
  }

  // ------------------------------------------------------------------ list (city-aware, paging)

  @Test
  void listBoundsSearchAndCityAwareness() throws Exception {
    City lucknowLike = city();
    City other = city();
    Caller broker = broker(lucknowLike, other);
    String p1 = phone10();
    String p2 = phone10();
    String a = manualLead(broker, lucknowLike, "Ravi Kumar", p1);
    String b = manualLead(broker, other, "Sunita_Devi", p2);

    for (String bad :
        List.of("size=51", "size=0", "page=-1", "stage=UNKNOWN", "sort=NAME", "followUpDue=SOON")) {
      call(get(CRM + "/leads?" + bad), broker).andExpect(status().isBadRequest());
    }
    call(get(CRM + "/leads").param("q", "x".repeat(101)), broker)
        .andExpect(status().isBadRequest());
    assertThat(ok(get(CRM + "/leads?size=50"), broker).get("size").asInt()).isEqualTo(50);

    JsonNode byCity = ok(get(CRM + "/leads?city=" + other.slug()), broker);
    assertThat(ids(byCity)).containsExactly(b);
    assertThat(byCity.get("items").get(0).get("city").get("slug").asText()).isEqualTo(other.slug());
    assertThat(ids(ok(get(CRM + "/leads").param("q", "RAVI"), broker))).containsExactly(a);
    assertThat(ids(ok(get(CRM + "/leads").param("q", p2.substring(4)), broker))).containsExactly(b);
    assertThat(ids(ok(get(CRM + "/leads").param("q", "91" + p1), broker))).containsExactly(a);
    // LIKE wildcards are literal.
    assertThat(ids(ok(get(CRM + "/leads").param("q", "%"), broker))).isEmpty();
    assertThat(ids(ok(get(CRM + "/leads").param("q", "it__"), broker))).isEmpty();
    assertThat(ids(ok(get(CRM + "/leads").param("q", "ITA_d"), broker))).containsExactly(b);
    assertThat(ok(get(CRM + "/leads?page=5"), broker).get("items").size()).isZero();

    // Moving a lead to another served city moves it between city filters.
    patchLead(broker, a, "\"city\":\"%s\"".formatted(other.slug())).andExpect(status().isOk());
    assertThat(ids(ok(get(CRM + "/leads?city=" + lucknowLike.slug()), broker))).isEmpty();
    assertThat(ok(get(CRM + "/leads?city=" + other.slug()), broker).get("totalItems").asLong())
        .isEqualTo(2);
  }

  // ------------------------------------------------------------------ fix round 1 re-check

  private ResultActions visitWith(Caller broker, String leadId, String propertyId)
      throws Exception {
    return call(
        post(CRM + "/leads/" + leadId + "/site-visits")
            .content(
                "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\"}"
                    .formatted(in(Duration.ofDays(1)), propertyId)),
        broker);
  }

  private void setListingStatus(String listingId, String status) {
    jdbc.update("update properties set status = ? where public_id = ?", status, listingId);
  }

  @Test
  void propertyRuleAllowsActiveOwnOrLinkedListingsOnly() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller other = broker(city);
    String othersActive = listing(other, city);
    String othersLater = listing(other, city);
    String own = listing(broker, city);
    String leadId =
        ok(
                post(CRM + "/leads")
                    .content(
                        ("{\"contactName\":\"Rule\",\"contactPhone\":\"%s\",\"city\":\"%s\","
                                + "\"interestedPropertyIds\":[\"%s\"]}")
                            .formatted(phone10(), city.slug(), othersLater)),
                broker)
            .get("id")
            .asText();

    // Another poster's ACTIVE listing: allowed.
    visitWith(broker, leadId, othersActive).andExpect(status().isCreated());
    // On the lead's list, even after it stops being ACTIVE.
    setListingStatus(othersLater, "PAUSED");
    visitWith(broker, leadId, othersLater).andExpect(status().isCreated());
    // Own listing in any status.
    setListingStatus(own, "DRAFT");
    visitWith(broker, leadId, own).andExpect(status().isCreated());

    // Another poster's non-ACTIVE listing not on the lead, and unknown ids: one answer.
    for (String st : List.of("DRAFT", "PENDING_REVIEW", "REJECTED", "SUSPENDED", "EXPIRED")) {
      setListingStatus(othersActive, st);
      visitWith(broker, leadId, othersActive)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
      call(
              post(CRM + "/leads")
                  .content(
                      ("{\"contactName\":\"R\",\"contactPhone\":\"%s\",\"city\":\"%s\","
                              + "\"interestedPropertyIds\":[\"%s\"]}")
                          .formatted(phone10(), city.slug(), othersActive)),
              broker)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
    }
    visitWith(broker, leadId, UNKNOWN_ID)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
    patchLead(broker, leadId, "\"interestedPropertyIds\":[\"%s\"]".formatted(UNKNOWN_ID))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
  }

  @Test
  void archiveCancelsEveryOpenFollowUpVisitAndReminder() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Many Open", phone10());
    List<String> followUps = new ArrayList<>();
    List<String> visits = new ArrayList<>();
    for (int i = 1; i <= 4; i++) {
      followUps.add(followUp(broker, leadId, CLOCK.instant().plus(Duration.ofHours(i * 5L))));
      visits.add(visit(broker, leadId, CLOCK.instant().plus(Duration.ofHours(i * 7L))));
    }
    // One already closed stays as it was.
    ok(patch(CRM + "/follow-ups/" + followUps.get(3)).content("{\"status\":\"DONE\"}"), broker);
    ok(patch(CRM + "/site-visits/" + visits.get(3)).content("{\"status\":\"NO_SHOW\"}"), broker);

    call(post(CRM + "/leads/" + leadId + "/archive"), broker).andExpect(status().isNoContent());

    JsonNode detail = lead(broker, leadId);
    for (JsonNode f : detail.get("followUps")) {
      String id = f.get("id").asText();
      assertThat(f.get("status").asText())
          .isEqualTo(id.equals(followUps.get(3)) ? "DONE" : "CANCELLED");
      assertThat(reminderAt(id)).isNull();
    }
    for (JsonNode v : detail.get("siteVisits")) {
      assertThat(v.get("status").asText())
          .isEqualTo(v.get("id").asText().equals(visits.get(3)) ? "NO_SHOW" : "CANCELLED");
    }
    assertThat(detail.get("followUps").size()).isEqualTo(4);
    assertThat(detail.get("siteVisits").size()).isEqualTo(4);
    assertThat(detail.has("nextFollowUpAt")).isFalse();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notifications where user_id = ? and scheduled_at > ?",
                Integer.class,
                broker.id(),
                Timestamp.from(CLOCK.instant())))
        .isZero();
    // Nothing shows up later either.
    CLOCK.advance(Duration.ofDays(2));
    for (JsonNode n : ok(get("/api/v1/me/notifications"), broker).get("items")) {
      assertThat(n.path("target").path("type").asText()).isNotEqualTo("FOLLOW_UP");
    }
    CLOCK.set(ist(WED, 23, 30));
    dailySummary.run();
    assertThat(summaries(broker)).isZero();
  }

  @Test
  void leadDetailCapsFollowUpsAndVisitsAtFifty() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Busy", phone10());
    Instant base = CLOCK.instant();
    for (int i = 1; i <= 53; i++) {
      followUp(broker, leadId, base.plus(Duration.ofHours(i)));
      visit(broker, leadId, base.plus(Duration.ofHours(i)));
    }
    JsonNode detail = lead(broker, leadId);
    assertThat(detail.get("followUps").size()).isEqualTo(50);
    assertThat(detail.get("siteVisits").size()).isEqualTo(50);
    assertThat(detail.get("activities").size()).isEqualTo(20);
    // Latest first: the newest 50 are kept.
    assertThat(Instant.parse(detail.get("followUps").get(0).get("dueAt").asText()))
        .isEqualTo(base.plus(Duration.ofHours(53)));
    assertThat(Instant.parse(detail.get("followUps").get(49).get("dueAt").asText()))
        .isEqualTo(base.plus(Duration.ofHours(4)));
    assertThat(Instant.parse(detail.get("siteVisits").get(0).get("scheduledAt").asText()))
        .isEqualTo(base.plus(Duration.ofHours(53)));
    // The earliest open follow-up still drives nextFollowUpAt.
    assertThat(nextFollowUp(broker, leadId)).isEqualTo(base.plus(Duration.ofHours(1)));
  }

  @Autowired private javax.sql.DataSource dataSource;

  @Test
  void lockWaitTimeoutAnswers409ConcurrentUpdate() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Locked", phone10());
    int version = lead(broker, leadId).get("version").asInt();
    java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<?> holder =
          pool.submit(() -> {
            try (java.sql.Connection c = dataSource.getConnection()) {
              c.setAutoCommit(false);
              try (var st =
                  c.prepareStatement("select id from leads where public_id = ? for update")) {
                st.setString(1, leadId);
                st.executeQuery().close();
              }
              locked.countDown();
              release.await(120, java.util.concurrent.TimeUnit.SECONDS);
              c.rollback();
            }
            return null;
          });
      assertThat(locked.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      call(
              patch(CRM + "/leads/" + leadId)
                  .content("{\"version\":%d,\"stage\":\"WON\"}".formatted(version)),
              broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"))
          .andExpect(jsonPath("$.retryable").value(true));
      release.countDown();
      holder.get();
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    // Nothing was written; the same request now succeeds.
    assertThat(stage(broker, leadId)).isEqualTo("NEW");
    patchLead(broker, leadId, "\"stage\":\"WON\"").andExpect(status().isOk());
  }
}
