package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;

/** REQ-005 with the launch offer running (test default): verified brokers are on BROKER_PRO. */
@Testcontainers(disabledWithoutDocker = true)
class SubscriptionIntegrationTest extends SubscriptionFixtures {

  private static final String PRO_UPDATE =
      """
      {"name":"Pro","pricePaise":99900,"quarterlyDiscountPct":10,"yearlyDiscountPct":20,
       "maxActiveListings":%d,"maxOperatingCities":3,"crmEnabled":true,"smsReminders":true,
       "dailySummarySms":true,"featuredPerMonth":2,"priorityReview":false,"isActive":true,
       "version":%d}
      """;

  private int version(String code) {
    return jdbc.queryForObject("select version from plans where code = ?", Integer.class, code);
  }

  private void restorePro() {
    jdbc.update(
        "update plans set name = 'Pro', max_active_listings = 25, max_open_leads = NULL,"
            + " is_active = true where code = 'BROKER_PRO'");
  }

  @Test
  void catalogueIsPublicShowsActivePlansBySortOrderAndFiltersByAudience() throws Exception {
    JsonNode broker = read(call(get("/api/v1/plans").param("audience", "BROKER"), null));
    List<String> codes = new ArrayList<>();
    broker.forEach(p -> codes.add(p.get("code").asText()));
    assertThat(codes).containsExactly("BROKER_STARTER", "BROKER_PRO", "BROKER_BUSINESS");
    JsonNode pro = broker.get(1);
    assertThat(pro.get("pricePaise").asLong()).isEqualTo(99_900);
    assertThat(pro.get("maxActiveListings").asInt()).isEqualTo(25);
    assertThat(pro.has("maxOpenLeads")).isFalse(); // unlimited
    assertThat(pro.get("yearlyDiscountPct").asInt()).isEqualTo(20);
    assertThat(pro.get("kind").asText()).isEqualTo("PLAN");
    assertThat(pro.has("version")).isFalse();

    JsonNode all = read(call(get("/api/v1/plans"), null).andExpect(status().isOk()));
    assertThat(all.size()).isEqualTo(6);
    assertThat(all.get(0).get("code").asText()).isEqualTo("OWNER_FREE");
  }

  @Test
  void mySubscriptionShowsTheEffectivePlanAndUsage() throws Exception {
    Object[] city = city();
    call(get("/api/v1/me/subscription"), null).andExpect(status().isUnauthorized());

    Caller owner = user(null, 0);
    String listing = draft(owner, (String) city[1]);
    forceActive(listing);
    call(get("/api/v1/me/subscription"), owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.plan.code").value("OWNER_FREE"))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.source").value("FREE"))
        .andExpect(jsonPath("$.endsAt").doesNotExist())
        .andExpect(jsonPath("$.usage.activeListings").value(1))
        .andExpect(jsonPath("$.usage.openLeads").value(0));

    Caller pending = user("PENDING", (Long) city[0]);
    call(get("/api/v1/me/subscription"), pending)
        .andExpect(jsonPath("$.plan.code").value("OWNER_FREE"));

    Caller broker = user("VERIFIED", (Long) city[0]);
    call(
            post("/api/v1/crm/leads")
                .content(
                    "{\"contactName\":\"Ravi\",\"contactPhone\":\"9876500001\",\"city\":\"%s\"}"
                        .formatted(city[1])),
            broker)
        .andExpect(status().isCreated());
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.source").value("LAUNCH_OFFER"))
        .andExpect(jsonPath("$.endsAt").doesNotExist()) // public launch not dated
        .andExpect(jsonPath("$.usage.activeListings").value(0))
        .andExpect(jsonPath("$.usage.openLeads").value(1));
  }

  @Test
  void ownerHasOneListingAndVerifiedBrokerTwentyFiveDuringTheOffer() throws Exception {
    Object[] city = city();
    String slug = (String) city[1];
    Caller owner = user(null, 0);
    String first = draft(owner, slug);
    String second = draft(owner, slug);
    call(post("/api/v1/properties/" + first + "/submit"), owner).andExpect(status().isOk());
    call(post("/api/v1/properties/" + second + "/submit"), owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"))
        .andExpect(jsonPath("$.limit").value(1));

    Caller broker = user("VERIFIED", (Long) city[0]);
    for (int i = 0; i < 25; i++) {
      forceActive(draft(broker, slug));
    }
    String extra = draft(broker, slug);
    call(post("/api/v1/properties/" + extra + "/submit"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"))
        .andExpect(jsonPath("$.limit").value(25));
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.usage.activeListings").value(25));
  }

  @Test
  void adminEditsAPlanAndTheNewLimitAppliesAtOnce() throws Exception {
    Object[] city = city();
    Caller admin = user(null, 0, "MODERATOR", "ADMIN");
    Caller moderator = user(null, 0, "MODERATOR");
    Caller broker = user("VERIFIED", (Long) city[0]);
    forceActive(draft(broker, (String) city[1]));
    String next = draft(broker, (String) city[1]);

    call(get("/api/v1/admin/plans"), moderator).andExpect(status().isForbidden());
    int v = version("BROKER_PRO");
    call(put("/api/v1/admin/plans/BROKER_PRO").content(PRO_UPDATE.formatted(1, v)), moderator)
        .andExpect(status().isForbidden());
    call(put("/api/v1/admin/plans/NOPE").content(PRO_UPDATE.formatted(1, 0)), admin)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_FOUND"));
    call(put("/api/v1/admin/plans/BROKER_PRO").content(PRO_UPDATE.formatted(-1, v)), admin)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    try {
      call(put("/api/v1/admin/plans/BROKER_PRO").content(PRO_UPDATE.formatted(1, v)), admin)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.code").value("BROKER_PRO"))
          .andExpect(jsonPath("$.maxActiveListings").value(1))
          .andExpect(jsonPath("$.maxOpenLeads").doesNotExist())
          .andExpect(jsonPath("$.isActive").value(true))
          .andExpect(jsonPath("$.version").value(v + 1));
      // The same stale version again → conflict, nothing written.
      call(put("/api/v1/admin/plans/BROKER_PRO").content(PRO_UPDATE.formatted(7, v)), admin)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

      call(post("/api/v1/properties/" + next + "/submit"), broker)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.limit").value(1));

      JsonNode list = read(call(get("/api/v1/admin/plans"), admin).andExpect(status().isOk()));
      assertThat(list.size()).isEqualTo(6);
      assertThat(list.get(4).get("maxActiveListings").asInt()).isEqualTo(1);
    } finally {
      restorePro();
    }
    call(post("/api/v1/properties/" + next + "/submit"), broker).andExpect(status().isOk());
  }

  @Test
  void inactivePlanIsHiddenFromTheCatalogueButStillListedForAdmins() throws Exception {
    Caller admin = user(null, 0, "ADMIN");
    try {
      jdbc.update("update plans set is_active = false where code = 'BROKER_PRO'");
      JsonNode broker = read(call(get("/api/v1/plans").param("audience", "BROKER"), null));
      assertThat(broker.size()).isEqualTo(2);
      JsonNode list = read(call(get("/api/v1/admin/plans"), admin));
      assertThat(list.get(4).get("isActive").asBoolean()).isFalse();
    } finally {
      restorePro();
    }
  }

  @Test
  void proBrokerGetsFollowUpRemindersAlsoBySms() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    String lead =
        read(call(
                    post("/api/v1/crm/leads")
                        .content(
                            "{\"contactName\":\"Sms\",\"contactPhone\":\"9876500002\","
                                + "\"city\":\"%s\"}".formatted(city[1])),
                    broker)
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    String due = Instant.now().plus(Duration.ofHours(2)).toString();
    String followUp =
        read(call(
                    post("/api/v1/crm/leads/" + lead + "/follow-ups")
                        .content("{\"dueAt\":\"%s\"}".formatted(due)),
                    broker)
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    assertThat(channels(broker.id(), "FOLLOW_UP_DUE")).containsExactly("IN_APP", "SMS");

    // Cancelling withdraws the pending SMS together with the in-app item.
    call(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                    "/api/v1/crm/follow-ups/" + followUp)
                .content("{\"status\":\"CANCELLED\"}"),
            broker)
        .andExpect(status().isOk());
    assertThat(channels(broker.id(), "FOLLOW_UP_DUE")).isEmpty();
  }
}
