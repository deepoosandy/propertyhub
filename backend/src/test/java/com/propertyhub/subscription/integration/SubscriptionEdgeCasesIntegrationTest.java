package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.DailySummaryService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;

/** QA T-025: REQ-005 boundaries, downgrades below usage, admin validation and SMS rows. */
@Testcontainers(disabledWithoutDocker = true)
class SubscriptionEdgeCasesIntegrationTest extends SubscriptionFixtures {

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @Autowired private DailySummaryService dailySummary;

  private static final String PRO =
      """
      {"name":"Pro","pricePaise":99900,"quarterlyDiscountPct":10,"yearlyDiscountPct":20,
       %s"maxOperatingCities":3,"crmEnabled":true,"smsReminders":true,
       "dailySummarySms":true,"featuredPerMonth":2,"priorityReview":false,"isActive":true
       %s}
      """;

  private int version(String code) {
    return jdbc.queryForObject("select version from plans where code = ?", Integer.class, code);
  }

  private void restore() {
    jdbc.update(
        "update plans set name = 'Pro', max_active_listings = 25, max_open_leads = NULL,"
            + " is_active = true where code = 'BROKER_PRO'");
    jdbc.update("update plans set max_active_listings = 1 where code = 'OWNER_FREE'");
  }

  private String manualLead(Caller broker, String slug, String phone) throws Exception {
    return read(call(
                post("/api/v1/crm/leads")
                    .content(
                        "{\"contactName\":\"Edge\",\"contactPhone\":\"%s\",\"city\":\"%s\"}"
                            .formatted(phone, slug)),
                broker)
            .andExpect(status().isCreated()))
        .get("id")
        .asText();
  }

  private String listingStatus(String listingId) {
    return jdbc.queryForObject(
        "select status from properties where public_id = ?", String.class, listingId);
  }

  @Test
  void pendingAndRejectedBrokersAreOnOwnerFree() throws Exception {
    Object[] city = city();
    for (String s : List.of("PENDING", "REJECTED")) {
      Caller b = user(s, (Long) city[0]);
      call(get("/api/v1/me/subscription"), b)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.plan.code").value("OWNER_FREE"))
          .andExpect(jsonPath("$.plan.maxActiveListings").value(1))
          .andExpect(jsonPath("$.source").value("FREE"))
          .andExpect(jsonPath("$.endsAt").doesNotExist());
    }
  }

  @Test
  void adminLoweringTheListingLimitBelowUsageKeepsListingsButBlocksNewOnes() throws Exception {
    Object[] city = city();
    String slug = (String) city[1];
    Caller admin = user(null, 0, "ADMIN");
    Caller broker = user("VERIFIED", (Long) city[0]);
    List<String> live = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      String id = draft(broker, slug);
      forceActive(id);
      live.add(id);
    }
    String a = draft(broker, slug);
    String b = draft(broker, slug);
    try {
      // Exact boundary: limit 4 with 3 counted → one more allowed, then blocked.
      call(
              put("/api/v1/admin/plans/BROKER_PRO")
                  .content(
                      PRO.formatted(
                          "\"maxActiveListings\":4,", ",\"version\":" + version("BROKER_PRO"))),
              admin)
          .andExpect(status().isOk());
      call(post("/api/v1/properties/" + a + "/submit"), broker).andExpect(status().isOk());
      call(post("/api/v1/properties/" + b + "/submit"), broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"))
          .andExpect(jsonPath("$.limit").value(4));

      // Below usage (4 counted, limit 1): nothing removed or paused, new submits blocked.
      call(
              put("/api/v1/admin/plans/BROKER_PRO")
                  .content(
                      PRO.formatted(
                          "\"maxActiveListings\":1,", ",\"version\":" + version("BROKER_PRO"))),
              admin)
          .andExpect(status().isOk());
      for (String id : live) {
        assertThat(listingStatus(id)).isEqualTo("ACTIVE");
      }
      assertThat(listingStatus(a)).isEqualTo("PENDING_REVIEW");
      call(get("/api/v1/me/subscription"), broker)
          .andExpect(jsonPath("$.plan.maxActiveListings").value(1))
          .andExpect(jsonPath("$.usage.activeListings").value(4));
      call(post("/api/v1/properties/" + b + "/submit"), broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.limit").value(1));

      // Absent limit = unlimited: the same submit now passes.
      call(
              put("/api/v1/admin/plans/BROKER_PRO")
                  .content(PRO.formatted("", ",\"version\":" + version("BROKER_PRO"))),
              admin)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.maxActiveListings").doesNotExist());
      call(post("/api/v1/properties/" + b + "/submit"), broker).andExpect(status().isOk());
    } finally {
      restore();
    }
  }

  @Test
  void ownerUnlimitedWhenAdminClearsTheOwnerFreeLimit() throws Exception {
    Object[] city = city();
    Caller owner = user(null, 0);
    forceActive(draft(owner, (String) city[1]));
    String second = draft(owner, (String) city[1]);
    call(post("/api/v1/properties/" + second + "/submit"), owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.limit").value(1));
    try {
      jdbc.update("update plans set max_active_listings = NULL where code = 'OWNER_FREE'");
      call(post("/api/v1/properties/" + second + "/submit"), owner).andExpect(status().isOk());
    } finally {
      restore();
    }
  }

  @Test
  void loweredLeadLimitBlocksManualLeadsOnlyAndArchivedLeadsDoNotCount() throws Exception {
    Object[] city = city();
    String slug = (String) city[1];
    Caller broker = user("VERIFIED", (Long) city[0]);
    String first = manualLead(broker, slug, "9876511001");
    manualLead(broker, slug, "9876511002");
    manualLead(broker, slug, "9876511003");
    try {
      jdbc.update("update plans set max_open_leads = 2 where code = 'BROKER_PRO'");
      call(
              post("/api/v1/crm/leads")
                  .content(
                      "{\"contactName\":\"Over\",\"contactPhone\":\"9876511004\",\"city\":\"%s\"}"
                          .formatted(slug)),
              broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("LEAD_LIMIT_REACHED"))
          .andExpect(jsonPath("$.limit").value(2));
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from leads where owner_user_id = ? and deleted_at is null",
                  Integer.class,
                  broker.id()))
          .isEqualTo(3);

      // Archived leads stop counting (3 → 2 open), still at the limit; raising it to 3 frees one.
      call(post("/api/v1/crm/leads/" + first + "/archive"), broker)
          .andExpect(status().isNoContent());
      call(get("/api/v1/me/subscription"), broker)
          .andExpect(jsonPath("$.usage.openLeads").value(2));
      call(
              post("/api/v1/crm/leads")
                  .content(
                      "{\"contactName\":\"Over\",\"contactPhone\":\"9876511004\",\"city\":\"%s\"}"
                          .formatted(slug)),
              broker)
          .andExpect(status().isConflict());
      jdbc.update("update plans set max_open_leads = 3 where code = 'BROKER_PRO'");
      manualLead(broker, slug, "9876511004");
      call(
              post("/api/v1/crm/leads")
                  .content(
                      "{\"contactName\":\"Over\",\"contactPhone\":\"9876511005\",\"city\":\"%s\"}"
                          .formatted(slug)),
              broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.limit").value(3));
    } finally {
      restore();
    }
  }

  @Test
  void adminEditValidationAndAuth() throws Exception {
    Caller admin = user(null, 0, "ADMIN");
    int v = version("BROKER_PRO");
    String ok = PRO.formatted("\"maxActiveListings\":25,", ",\"version\":" + v);
    call(get("/api/v1/admin/plans"), null).andExpect(status().isUnauthorized());
    call(put("/api/v1/admin/plans/BROKER_PRO").content(ok), null)
        .andExpect(status().isUnauthorized());
    call(put("/api/v1/admin/plans/BROKER_PRO").content(ok), user("VERIFIED", 1))
        .andExpect(status().isForbidden());
    // missing version
    call(
            put("/api/v1/admin/plans/BROKER_PRO")
                .content(PRO.formatted("\"maxActiveListings\":25,", "")),
            admin)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    for (String bad :
        List.of(
            ok.replace("\"quarterlyDiscountPct\":10", "\"quarterlyDiscountPct\":91"),
            ok.replace("\"pricePaise\":99900", "\"pricePaise\":-1"),
            ok.replace("\"featuredPerMonth\":2", "\"featuredPerMonth\":-1"),
            ok.replace("\"maxOperatingCities\":3", "\"maxOperatingCities\":-3"),
            ok.replace("\"name\":\"Pro\"", "\"name\":\"" + "x".repeat(61) + "\""),
            ok.replace("\"name\":\"Pro\"", "\"name\":\"  \""))) {
      call(put("/api/v1/admin/plans/BROKER_PRO").content(bad), admin)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
    call(put("/api/v1/admin/plans/" + "X".repeat(41)).content(ok), admin)
        .andExpect(status().isBadRequest());
    call(put("/api/v1/admin/plans/UNKNOWN_PLAN").content(ok), admin)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));
    assertThat(version("BROKER_PRO")).isEqualTo(v);
  }

  @Test
  void responseShapesMatchTheContract() throws Exception {
    Caller admin = user(null, 0, "ADMIN");
    JsonNode plan = read(call(get("/api/v1/plans"), null)).get(0);
    for (String f :
        List.of(
            "code",
            "audience",
            "kind",
            "name",
            "pricePaise",
            "durationDays",
            "quarterlyDiscountPct",
            "yearlyDiscountPct",
            "crmEnabled",
            "smsReminders",
            "dailySummarySms",
            "featuredPerMonth",
            "priorityReview")) {
      assertThat(plan.has(f)).as(f).isTrue();
    }
    assertThat(plan.has("isActive")).isFalse();
    assertThat(plan.has("sortOrder")).isFalse();
    assertThat(plan.has("id")).isFalse();
    JsonNode adminPlan = read(call(get("/api/v1/admin/plans"), admin)).get(0);
    assertThat(adminPlan.has("isActive")).isTrue();
    assertThat(adminPlan.has("sortOrder")).isTrue();
    assertThat(adminPlan.has("version")).isTrue();
    assertThat(adminPlan.has("durationDays")).isTrue();
    assertThat(adminPlan.has("id")).isFalse();
  }

  @Test
  void reschedulingAProFollowUpMovesItsSmsAndInAppRows() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    String lead = manualLead(broker, (String) city[1], "9876512001");
    Instant due = Instant.now().plus(Duration.ofHours(2)).truncatedTo(ChronoUnit.SECONDS);
    String followUp =
        read(call(
                    post("/api/v1/crm/leads/" + lead + "/follow-ups")
                        .content("{\"dueAt\":\"%s\"}".formatted(due)),
                    broker)
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    Instant later = due.plus(Duration.ofDays(1));
    call(
            patch("/api/v1/crm/follow-ups/" + followUp)
                .content("{\"dueAt\":\"%s\"}".formatted(later)),
            broker)
        .andExpect(status().isOk());
    assertThat(channels(broker.id(), "FOLLOW_UP_DUE")).containsExactly("IN_APP", "SMS");
    List<java.sql.Timestamp> at =
        jdbc.queryForList(
            "select scheduled_at from notifications where user_id = ?"
                + " and template_code = 'FOLLOW_UP_DUE'",
            java.sql.Timestamp.class,
            broker.id());
    assertThat(at).allSatisfy(t -> assertThat(t.toInstant()).isEqualTo(later));
    String phone =
        jdbc.queryForObject("select phone from users where id = ?", String.class, broker.id());
    assertThat(
            jdbc.queryForObject(
                "select recipient from notifications where user_id = ? and channel = 'SMS'"
                    + " and template_code = 'FOLLOW_UP_DUE'",
                String.class,
                broker.id()))
        .isEqualTo(phone);
  }

  @Test
  void proBrokerDailySummaryAlsoGoesBySms() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    String lead = manualLead(broker, (String) city[1], "9876513001");
    Instant endOfDay = LocalDate.now(IST).plusDays(1).atStartOfDay(IST).toInstant();
    Instant due = Instant.now().plus(Duration.ofMinutes(1));
    if (!due.isBefore(endOfDay)) {
      due = endOfDay.minusMillis(200);
    }
    call(
            post("/api/v1/crm/leads/" + lead + "/follow-ups")
                .content("{\"dueAt\":\"%s\"}".formatted(due)),
            broker)
        .andExpect(status().isCreated());
    dailySummary.run();
    assertThat(channels(broker.id(), "DAILY_SUMMARY")).containsExactly("IN_APP", "SMS");
    dailySummary.run(); // once per day
    assertThat(channels(broker.id(), "DAILY_SUMMARY")).hasSize(2);
  }
}
