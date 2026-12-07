package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.DailySummaryService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

/** REQ-005 after the launch offer: verified brokers fall back to BROKER_STARTER. */
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = "app.subscription.launch-offer-ends-at=2020-01-01T00:00:00Z")
class SubscriptionOfferEndedIntegrationTest extends SubscriptionFixtures {

  private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

  @Autowired private DailySummaryService dailySummary;

  private String lead(Caller broker, String citySlug, int n) throws Exception {
    return read(call(
            post("/api/v1/crm/leads")
                .content(
                    "{\"contactName\":\"Lead %d\",\"contactPhone\":\"98765%05d\",\"city\":\"%s\"}"
                        .formatted(n, n, citySlug)),
            broker))
        .path("id")
        .asText();
  }

  @Test
  void brokerIsOnStarterAndManualLeadsStopAtFiftyOpenOnes() throws Exception {
    Object[] city = city();
    String slug = (String) city[1];
    Caller broker = user("VERIFIED", (Long) city[0]);
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_STARTER"))
        .andExpect(jsonPath("$.source").value("FREE"))
        .andExpect(jsonPath("$.endsAt").doesNotExist());

    String first = null;
    for (int i = 1; i <= 50; i++) {
      String id = lead(broker, slug, i);
      assertThat(id).isNotEmpty();
      first = first == null ? id : first;
    }
    call(
            post("/api/v1/crm/leads")
                .content(
                    "{\"contactName\":\"Over\",\"contactPhone\":\"9876599999\",\"city\":\"%s\"}"
                        .formatted(slug)),
            broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LEAD_LIMIT_REACHED"))
        .andExpect(jsonPath("$.limit").value(50));
    call(get("/api/v1/me/subscription"), broker).andExpect(jsonPath("$.usage.openLeads").value(50));

    // A WON lead is no longer open: room for one more.
    call(patch("/api/v1/crm/leads/" + first).content("{\"stage\":\"WON\",\"version\":0}"), broker)
        .andExpect(status().isOk());
    assertThat(lead(broker, slug, 99_998)).isNotEmpty();

    // Enquiry leads always arrive, even at the limit (REQ-005 r5).
    String listing = draft(broker, slug);
    forceActive(listing);
    Caller buyer = user(null, 0);
    call(
            post("/api/v1/properties/" + listing + "/enquiries")
                .content("{\"name\":\"Rahul\",\"message\":\"Is it available?\"}")
                .with(r -> {
                  r.setRemoteAddr("10.55.0.7");
                  return r;
                }),
            buyer)
        .andExpect(status().isCreated());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from leads where owner_user_id = ? and source = 'ENQUIRY'",
                Integer.class,
                broker.id()))
        .isEqualTo(1);
  }

  @Test
  void starterBrokerGetsInAppRemindersAndSummaryButNoSms() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    String lead = lead(broker, (String) city[1], 1);
    Instant now = Instant.now();
    Instant endOfDay = LocalDate.now(IST).plusDays(1).atStartOfDay(IST).toInstant();
    Instant due = now.plus(Duration.ofMinutes(1));
    if (!due.isBefore(endOfDay)) {
      due = endOfDay.minusMillis(200);
    }
    call(
            post("/api/v1/crm/leads/" + lead + "/follow-ups")
                .content("{\"dueAt\":\"%s\"}".formatted(due)),
            broker)
        .andExpect(status().isCreated());
    dailySummary.run();

    assertThat(channels(broker.id(), "FOLLOW_UP_DUE")).containsExactly("IN_APP");
    assertThat(channels(broker.id(), "DAILY_SUMMARY")).containsExactly("IN_APP");
  }
}
