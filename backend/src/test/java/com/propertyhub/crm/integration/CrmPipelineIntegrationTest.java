package com.propertyhub.crm.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.DailySummaryService;
import com.propertyhub.crm.application.LeadCommands;
import com.propertyhub.crm.application.LeadService;
import com.propertyhub.crm.domain.LeadSearch;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

/** REQ-003/REQ-004 r3: the /crm pipeline against MySQL. */
@Testcontainers(disabledWithoutDocker = true)
class CrmPipelineIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_966_900_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();
  private static final String CRM = "/api/v1/crm";
  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private LeadService leadService;
  @Autowired private DailySummaryService dailySummary;
  @Autowired private EntityManagerFactory emf;

  private record Caller(long id, String publicId, String phone, String bearer) {}

  private record City(long id, String slug) {}

  // ------------------------------------------------------------------ fixtures

  private Caller user(String brokerStatus, City... cities) {
    String publicId = Ulid.generate();
    String phone = "+91" + PHONES.incrementAndGet();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Amit Broker', now(6), now(6))",
        publicId,
        phone);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    List<String> roles = new ArrayList<>(List.of("USER"));
    if (brokerStatus != null) {
      jdbc.update("insert into user_roles (user_id, role) values (?, 'BROKER')", id);
      roles.add("BROKER");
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
    return new Caller(id, publicId, phone, "Bearer " + tokens.issue(publicId, roles).value());
  }

  private Caller broker(City... cities) {
    return user("VERIFIED", cities);
  }

  private City city() {
    String slug = "crm-pipe-" + SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "Pipe " + slug,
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
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Pipeline test flat",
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
      request.header("Authorization", c.bearer());
    }
    return mvc.perform(request);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private JsonNode ok(MockHttpServletRequestBuilder request, Caller c) throws Exception {
    return read(call(request, c).andExpect(status().is2xxSuccessful()));
  }

  private String manualLead(Caller broker, City city, String name, String phone, String extra)
      throws Exception {
    return ok(
            post(CRM + "/leads")
                .content(
                    """
                    {"contactName":"%s","contactPhone":"%s","city":"%s"%s}
                    """
                        .formatted(name, phone, city.slug(), extra)),
            broker)
        .get("id")
        .asText();
  }

  private int notifications(String targetType, String targetId) {
    return jdbc.queryForObject(
        "select count(*) from notifications where target_type = ? and target_public_id = ?"
            + " and channel = 'IN_APP'",
        Integer.class,
        targetType,
        targetId);
  }

  private static String in(Duration d) {
    return Instant.now().plus(d).toString();
  }

  // ------------------------------------------------------------------ tests

  @Test
  void enquiryToWonFullFlow() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller buyer = user(null);
    String listing = listing(broker, city);

    call(
            post("/api/v1/properties/" + listing + "/enquiries")
                .content("{\"name\":\"Rahul\",\"message\":\"Is it available?\"}")
                .with(r -> {
                  r.setRemoteAddr("10.46.0." + (SEQ.incrementAndGet() % 250 + 1));
                  return r;
                }),
            buyer)
        .andExpect(status().isCreated());

    // The enquiry made a lead; the inbox links to it.
    JsonNode list = ok(get(CRM + "/leads"), broker);
    assertThat(list.get("totalItems").asLong()).isEqualTo(1);
    JsonNode lead = list.get("items").get(0);
    String leadId = lead.get("id").asText();
    assertThat(lead.get("stage").asText()).isEqualTo("NEW");
    assertThat(lead.get("source").asText()).isEqualTo("ENQUIRY");
    assertThat(lead.get("city").get("slug").asText()).isEqualTo(city.slug());
    assertThat(lead.get("interestedProperties").get(0).get("id").asText()).isEqualTo(listing);
    assertThat(
            ok(get("/api/v1/me/enquiries/received"), broker)
                .get("items")
                .get(0)
                .get("leadId")
                .asText())
        .isEqualTo(leadId);

    // Note, follow-up (+ reminder), reschedule moves the reminder.
    ok(
        post(CRM + "/leads/" + leadId + "/activities")
            .content("{\"type\":\"NOTE\",\"body\":\"Called\"}"),
        broker);
    JsonNode followUp =
        ok(
            post(CRM + "/leads/" + leadId + "/follow-ups")
                .content(
                    "{\"dueAt\":\"%s\",\"note\":\"Call back\"}".formatted(in(Duration.ofDays(1)))),
            broker);
    String followUpId = followUp.get("id").asText();
    assertThat(followUp.get("status").asText()).isEqualTo("PENDING");
    assertThat(notifications("FOLLOW_UP", followUpId)).isEqualTo(1);
    String newDue = in(Duration.ofDays(2));
    ok(
        patch(CRM + "/follow-ups/" + followUpId).content("{\"dueAt\":\"%s\"}".formatted(newDue)),
        broker);
    assertThat(notifications("FOLLOW_UP", followUpId)).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                    "select scheduled_at from notifications where target_public_id = ?"
                        + " and channel = 'IN_APP'",
                    java.sql.Timestamp.class,
                    followUpId)
                .toInstant())
        .isEqualTo(Instant.parse(newDue));
    JsonNode detail = ok(get(CRM + "/leads/" + leadId), broker);
    assertThat(Instant.parse(detail.get("nextFollowUpAt").asText()))
        .isEqualTo(Instant.parse(newDue));

    // A site visit on the enquired listing moves NEW → SITE_VISIT_SCHEDULED.
    JsonNode visit =
        ok(
            post(CRM + "/leads/" + leadId + "/site-visits")
                .content(
                    "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\",\"note\":\"Bring keys\"}"
                        .formatted(in(Duration.ofHours(30)), listing)),
            broker);
    assertThat(visit.get("property").get("id").asText()).isEqualTo(listing);
    assertThat(visit.get("leadName").asText()).isEqualTo("Rahul");
    detail = ok(get(CRM + "/leads/" + leadId), broker);
    assertThat(detail.get("stage").asText()).isEqualTo("SITE_VISIT_SCHEDULED");
    assertThat(detail.get("activities").get(0).get("type").asText()).isEqualTo("STAGE_CHANGE");
    assertThat(detail.get("activities").get(0).get("toStage").asText())
        .isEqualTo("SITE_VISIT_SCHEDULED");
    assertThat(detail.get("enquiries").get(0).get("message").asText())
        .isEqualTo("Is it available?");
    assertThat(detail.get("siteVisits").get(0).get("note").asText()).isEqualTo("Bring keys");

    ok(
        patch(CRM + "/site-visits/" + visit.get("id").asText())
            .content(
                "{\"status\":\"COMPLETED\",\"outcomeNote\":\"Liked it\",\"feedbackRating\":4}"),
        broker);
    call(
            patch(CRM + "/site-visits/" + visit.get("id").asText())
                .content("{\"status\":\"NO_SHOW\"}"),
            broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SITE_VISIT_CLOSED"));

    // Done follow-up withdraws the reminder; the lead has no next follow-up.
    ok(
        patch(CRM + "/follow-ups/" + followUpId)
            .content("{\"status\":\"DONE\",\"note\":\"Will buy\"}"),
        broker);
    assertThat(notifications("FOLLOW_UP", followUpId)).isZero();

    detail = ok(get(CRM + "/leads/" + leadId), broker);
    assertThat(detail.has("nextFollowUpAt")).isFalse();
    int version = detail.get("version").asInt();
    JsonNode won =
        ok(
            patch(CRM + "/leads/" + leadId)
                .content("{\"stage\":\"WON\",\"version\":%d}".formatted(version)),
            broker);
    assertThat(won.get("stage").asText()).isEqualTo("WON");
    // stale version
    call(
            patch(CRM + "/leads/" + leadId)
                .content("{\"stage\":\"NEGOTIATION\",\"version\":%d}".formatted(version)),
            broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

    JsonNode dashboard = ok(get(CRM + "/dashboard"), broker);
    assertThat(dashboard.get("stageCounts").get("WON").asLong()).isEqualTo(1);
    assertThat(dashboard.get("newLeads").asLong()).isEqualTo(1);
    assertThat(dashboard.get("activeListings").asLong()).isEqualTo(1);
    JsonNode timeline = ok(get(CRM + "/leads/" + leadId + "/activities?size=50"), broker);
    assertThat(timeline.get("items").get(0).get("toStage").asText()).isEqualTo("WON");
  }

  @Test
  void accessNeedsAVerifiedBrokerAndOwnLeads() throws Exception {
    City city = city();
    Caller owner = user(null);
    Caller pending = user("PENDING", city);
    Caller broker = broker(city);
    Caller other = broker(city);
    String leadId =
        manualLead(broker, city, "Priya", "98111" + (10000 + SEQ.incrementAndGet()), "");

    call(get(CRM + "/dashboard"), owner)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_ACCESS_DENIED"));
    call(get(CRM + "/leads"), pending)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_BROKER_NOT_VERIFIED"))
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
    call(get(CRM + "/leads/" + leadId), other)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LEAD_NOT_FOUND"));
    call(post(CRM + "/leads/" + leadId + "/archive"), other).andExpect(status().isNotFound());
    call(get(CRM + "/leads/" + leadId), null).andExpect(status().isUnauthorized());
  }

  @Test
  void manualLeadsDuplicatesCitiesAndArchive() throws Exception {
    City served = city();
    City notServed = city();
    Caller broker = broker(served);
    String phone = "9822" + (100000 + SEQ.incrementAndGet());
    String first =
        manualLead(
            broker,
            served,
            "Walk In",
            phone,
            ",\"source\":\"WALK_IN\",\"requirement\":"
                + "{\"transactionType\":\"SALE\",\"bedrooms\":[2,3],\"budgetMax\":9000000}");

    call(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"Again\",\"contactPhone\":\"+91%s\",\"city\":\"%s\"}"
                        .formatted(phone, served.slug())),
            broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LEAD_DUPLICATE"))
        .andExpect(jsonPath("$.leadId").value(first));
    call(
            post(CRM + "/leads")
                .content(
                    "{\"contactName\":\"X\",\"contactPhone\":\"9833000001\",\"city\":\"%s\"}"
                        .formatted(notServed.slug())),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CITY_NOT_SERVED"));

    JsonNode lead = ok(get(CRM + "/leads/" + first), broker);
    assertThat(lead.get("source").asText()).isEqualTo("WALK_IN");
    assertThat(lead.get("requirement").get("bedrooms").size()).isEqualTo(2);
    call(
            patch(CRM + "/leads/" + first)
                .content(
                    "{\"stage\":\"LOST\",\"version\":%d}".formatted(lead.get("version").asInt())),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("LOST_REASON_REQUIRED"));
    JsonNode lost =
        ok(
            patch(CRM + "/leads/" + first)
                .content(
                    "{\"stage\":\"LOST\",\"lostReason\":\"BUDGET_MISMATCH\",\"lostNote\":\"Too high\","
                        + "\"version\":%d}".formatted(lead.get("version").asInt())),
            broker);
    assertThat(lost.get("lostReason").asText()).isEqualTo("BUDGET_MISMATCH");
    JsonNode reopened =
        ok(
            patch(CRM + "/leads/" + first)
                .content(
                    "{\"stage\":\"CONTACTED\",\"version\":%d}"
                        .formatted(lost.get("version").asInt())),
            broker);
    assertThat(reopened.has("lostReason")).isFalse();

    call(post(CRM + "/leads/" + first + "/archive"), broker).andExpect(status().isNoContent());
    assertThat(ok(get(CRM + "/leads"), broker).get("totalItems").asLong()).isZero();
    assertThat(ok(get(CRM + "/leads?archived=true"), broker).get("totalItems").asLong())
        .isEqualTo(1);
    call(patch(CRM + "/leads/" + first).content("{\"notes\":\"x\",\"version\":99}"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LEAD_ARCHIVED"));
    String second = manualLead(broker, served, "New Again", phone, "");
    assertThat(second).isNotEqualTo(first);
    call(post(CRM + "/leads/" + first + "/unarchive"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LEAD_DUPLICATE"))
        .andExpect(jsonPath("$.leadId").value(second));
  }

  @Test
  void listFiltersSortAndPaging() throws Exception {
    City a = city();
    City b = city();
    Caller broker = broker(a, b);
    String base = "97" + (10000000 + SEQ.incrementAndGet() * 100);
    String soon = manualLead(broker, a, "Soon Kumar", base.substring(0, 8) + "01", "");
    String later =
        manualLead(
            broker, a, "Later Singh", base.substring(0, 8) + "02", ",\"source\":\"REFERRAL\"");
    String none = manualLead(broker, b, "None Verma", base.substring(0, 8) + "03", "");
    String overdue = manualLead(broker, b, "Over Due", base.substring(0, 8) + "04", "");
    ok(
        post(CRM + "/leads/" + soon + "/follow-ups")
            .content("{\"dueAt\":\"%s\"}".formatted(in(Duration.ofDays(1)))),
        broker);
    ok(
        post(CRM + "/leads/" + later + "/follow-ups")
            .content("{\"dueAt\":\"%s\"}".formatted(in(Duration.ofDays(3)))),
        broker);
    jdbc.update(
        "update leads set next_follow_up_at = ? where public_id = ?",
        java.sql.Timestamp.from(Instant.now().minus(Duration.ofHours(2))),
        overdue);

    JsonNode all = ok(get(CRM + "/leads"), broker);
    List<String> order = new ArrayList<>();
    all.get("items").forEach(n -> order.add(n.get("id").asText()));
    assertThat(order).containsExactly(overdue, soon, later, none);

    assertThat(ids(ok(get(CRM + "/leads?followUpDue=OVERDUE"), broker))).containsExactly(overdue);
    assertThat(ids(ok(get(CRM + "/leads?followUpDue=UPCOMING"), broker)))
        .containsExactly(soon, later);
    assertThat(ids(ok(get(CRM + "/leads?source=REFERRAL"), broker))).containsExactly(later);
    assertThat(ids(ok(get(CRM + "/leads?city=" + b.slug()), broker)))
        .containsExactly(overdue, none);
    assertThat(ids(ok(get(CRM + "/leads?city=unknown-city"), broker))).isEmpty();
    assertThat(ids(ok(get(CRM + "/leads?q=singh"), broker))).containsExactly(later);
    assertThat(
            ids(ok(get(CRM + "/leads").param("q", "+91 " + base.substring(0, 8) + "03"), broker)))
        .containsExactly(none);
    assertThat(ids(ok(get(CRM + "/leads?stage=NEW&sort=CREATED"), broker)))
        .containsExactly(overdue, none, later, soon);
    JsonNode page = ok(get(CRM + "/leads?size=3&page=1"), broker);
    assertThat(page.get("totalItems").asLong()).isEqualTo(4);
    assertThat(page.get("totalPages").asInt()).isEqualTo(2);
    assertThat(ids(page)).containsExactly(none);
    call(get(CRM + "/leads?size=51"), broker).andExpect(status().isBadRequest());
  }

  @Test
  void listStatementCountIsConstantPerPage() throws Exception {
    City city = city();
    Caller few = broker(city);
    Caller many = broker(city);
    String fewListing = listing(few, city);
    String manyListing = listing(many, city);
    String prefix = "96" + (100000 + SEQ.incrementAndGet() * 10);
    for (int i = 0; i < 2; i++) {
      manualLead(
          few,
          city,
          "F" + i,
          prefix + "0" + i,
          ",\"interestedPropertyIds\":[\"" + fewListing + "\"]");
    }
    for (int i = 0; i < 8; i++) {
      manualLead(
          many,
          city,
          "M" + i,
          prefix + "1" + i,
          ",\"interestedPropertyIds\":[\"" + manyListing + "\"]");
    }
    LeadCommands.ListQuery query =
        new LeadCommands.ListQuery(
            null, null, null, null, null, false, LeadSearch.Sort.NEXT_FOLLOW_UP, 0, 20);
    Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      assertThat(leadService.list(few.id(), query).items()).hasSize(2);
      long forTwo = stats.getPrepareStatementCount();
      stats.clear();
      assertThat(leadService.list(many.id(), query).items()).hasSize(8);
      assertThat(stats.getPrepareStatementCount()).isEqualTo(forTwo);
    } finally {
      stats.setStatisticsEnabled(false);
    }
  }

  @Test
  void concurrentStageUpdatesGiveOneConflict() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String leadId = manualLead(broker, city, "Race", "9855" + (100000 + SEQ.incrementAndGet()), "");
    int version = ok(get(CRM + "/leads/" + leadId), broker).get("version").asInt();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      CyclicBarrier start = new CyclicBarrier(2);
      List<Future<Integer>> results = new ArrayList<>();
      for (String stage : List.of("CONTACTED", "NEGOTIATION")) {
        Callable<Integer> task =
            () -> {
              start.await();
              return call(
                      patch(CRM + "/leads/" + leadId)
                          .content("{\"stage\":\"%s\",\"version\":%d}".formatted(stage, version)),
                      broker)
                  .andReturn()
                  .getResponse()
                  .getStatus();
            };
        results.add(pool.submit(task));
      }
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> f : results) {
        statuses.add(f.get());
      }
      assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    } finally {
      pool.shutdownNow();
    }
    JsonNode timeline = ok(get(CRM + "/leads/" + leadId + "/activities"), broker);
    assertThat(timeline.get("totalItems").asLong()).isEqualTo(1);
  }

  @Test
  void dailySummaryIsSentOncePerBrokerPerDay() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller idle = broker(city);
    String leadId =
        manualLead(broker, city, "Summary", "9866" + (100000 + SEQ.incrementAndGet()), "");
    Instant now = Instant.now();
    Instant endOfDay = LocalDate.now(IST).plusDays(1).atStartOfDay(IST).toInstant();
    Instant due = now.plus(Duration.ofMinutes(1));
    if (!due.isBefore(endOfDay)) {
      due = endOfDay.minusMillis(200);
    }
    ok(
        post(CRM + "/leads/" + leadId + "/follow-ups").content("{\"dueAt\":\"%s\"}".formatted(due)),
        broker);

    dailySummary.run();
    dailySummary.run();

    String sql =
        "select count(*) from notifications where user_id = ? and template_code = 'DAILY_SUMMARY'"
            + " and channel = 'IN_APP'";
    assertThat(jdbc.queryForObject(sql, Integer.class, broker.id())).isEqualTo(1);
    assertThat(jdbc.queryForObject(sql, Integer.class, idle.id())).isZero();
    assertThat(
            jdbc.queryForObject(
                "select payload->>'$.followUps' from notifications where channel = 'IN_APP' and user_id = ?"
                    + " and template_code = 'DAILY_SUMMARY'",
                String.class,
                broker.id()))
        .isEqualTo("1");
  }

  @Test
  void archiveCancelsEveryOpenFollowUpVisitAndReminder() throws Exception {
    City city = city();
    Caller broker = broker(city);
    String lead =
        manualLead(broker, city, "Archive Me", "98" + PHONES.incrementAndGet() % 100_000_000L, "");
    List<String> followUps = new ArrayList<>();
    for (int i = 1; i <= 3; i++) {
      followUps.add(
          ok(
                  post(CRM + "/leads/" + lead + "/follow-ups")
                      .content("{\"dueAt\":\"%s\"}".formatted(in(Duration.ofHours(i)))),
                  broker)
              .get("id")
              .asText());
    }
    for (int i = 1; i <= 2; i++) {
      ok(
          post(CRM + "/leads/" + lead + "/site-visits")
              .content("{\"scheduledAt\":\"%s\"}".formatted(in(Duration.ofDays(i)))),
          broker);
    }
    for (String f : followUps) {
      assertThat(notifications("FOLLOW_UP", f)).isEqualTo(1);
    }

    call(post(CRM + "/leads/" + lead + "/archive"), broker).andExpect(status().isNoContent());

    Long leadId = jdbc.queryForObject("select id from leads where public_id = ?", Long.class, lead);
    assertThat(
            jdbc.queryForList(
                "select status from follow_ups where lead_id = ?", String.class, leadId))
        .hasSize(3)
        .containsOnly("CANCELLED");
    assertThat(
            jdbc.queryForList(
                "select status from site_visits where lead_id = ?", String.class, leadId))
        .hasSize(2)
        .containsOnly("CANCELLED");
    for (String f : followUps) {
      assertThat(notifications("FOLLOW_UP", f)).isZero();
    }
    JsonNode detail = ok(get(CRM + "/leads/" + lead), broker);
    JsonNode next = detail.path("nextFollowUpAt");
    assertThat(next.isMissingNode() || next.isNull()).isTrue();
  }

  @Test
  void onlyActiveOwnOrEnquiredListingsCanBeAttached() throws Exception {
    City city = city();
    Caller broker = broker(city);
    Caller other = broker(city);
    String foreignActive = listing(other, city);
    String foreignDraft = listing(other, city);
    String foreignRejected = listing(other, city);
    String ownDraft = listing(broker, city);
    jdbc.update(
        "update properties set status = 'DRAFT' where public_id in (?, ?)", foreignDraft, ownDraft);
    jdbc.update("update properties set status = 'REJECTED' where public_id = ?", foreignRejected);
    String unknown = Ulid.generate();

    List<String> bodies = new ArrayList<>();
    for (String bad : List.of(foreignDraft, foreignRejected, unknown)) {
      String body =
          call(
                  post(CRM + "/leads")
                      .content(
                          "{\"contactName\":\"P\",\"contactPhone\":\"98%08d\",\"city\":\"%s\",\"interestedPropertyIds\":[\"%s\"]}"
                              .formatted(SEQ.incrementAndGet(), city.slug(), bad)),
                  broker)
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"))
              .andReturn()
              .getResponse()
              .getContentAsString();
      bodies.add(body.replace(bad, ""));
    }
    assertThat(
            bodies.stream()
                .map(b -> b.replaceAll("\"(instance|requestId)\":\"[^\"]*\"", ""))
                .distinct())
        .hasSize(1);

    String lead =
        manualLead(
            broker,
            city,
            "Allowed",
            "97" + PHONES.incrementAndGet() % 100_000_000L,
            ",\"interestedPropertyIds\":[\"%s\",\"%s\"]".formatted(foreignActive, ownDraft));
    JsonNode detail = ok(get(CRM + "/leads/" + lead), broker);
    call(
            patch(CRM + "/leads/" + lead)
                .content(
                    "{\"interestedPropertyIds\":[\"%s\"],\"version\":%d}"
                        .formatted(foreignDraft, detail.get("version").asInt())),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
    for (String bad : List.of(foreignDraft, foreignRejected, unknown)) {
      call(
              post(CRM + "/leads/" + lead + "/site-visits")
                  .content(
                      "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\"}"
                          .formatted(in(Duration.ofDays(1)), bad)),
              broker)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("PROPERTY_NOT_ALLOWED"));
    }
    ok(
        post(CRM + "/leads/" + lead + "/site-visits")
            .content(
                "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\"}"
                    .formatted(in(Duration.ofDays(1)), ownDraft)),
        broker);

    // Once the lead enquired about a listing, it stays attachable even after it left ACTIVE.
    Long leadId = jdbc.queryForObject("select id from leads where public_id = ?", Long.class, lead);
    jdbc.update(
        "insert into enquiries (public_id, property_id, poster_user_id, lead_id, buyer_name,"
            + " buyer_phone, city_id, created_at)"
            + " select ?, p.id, p.posted_by_user_id, ?, 'P', '+919800000000', p.city_id, now(6)"
            + " from properties p where p.public_id = ?",
        Ulid.generate(),
        leadId,
        foreignDraft);
    ok(
        post(CRM + "/leads/" + lead + "/site-visits")
            .content(
                "{\"scheduledAt\":\"%s\",\"propertyId\":\"%s\"}"
                    .formatted(in(Duration.ofDays(2)), foreignDraft)),
        broker);
  }

  private static List<String> ids(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.get("items").forEach(n -> ids.add(n.get("id").asText()));
    return ids;
  }
}
