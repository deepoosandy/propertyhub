package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.subscription.application.DevPaymentTestBeans;
import com.propertyhub.subscription.application.SubscriptionJobs;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;

/**
 * The local-only simulated payment against MySQL; its beans are registered explicitly ({@link
 * DevPaymentTestBeans}) because the test profile does not include them.
 */
@Testcontainers(disabledWithoutDocker = true)
@Import(DevPaymentTestBeans.class)
class DevPaymentSimulationIntegrationTest extends SubscriptionFixtures {

  @Autowired SubscriptionJobs jobs;

  JsonNode checkout(Caller c, String body) throws Exception {
    return read(
        call(post("/api/v1/subscriptions/checkout").content(body), c)
            .andExpect(status().isCreated()));
  }

  ResultActions simulate(Caller c, JsonNode co, String outcome) throws Exception {
    return call(
        post("/api/v1/dev/payments/" + co.get("paymentId").asString() + "/simulate")
            .content("{\"outcome\":\"" + outcome + "\"}"),
        c);
  }

  String column(JsonNode co, String sql) {
    return jdbc.queryForObject(sql, String.class, co.get("paymentId").asString());
  }

  String paymentStatus(JsonNode co) {
    return column(co, "select status from payments where public_id = ?");
  }

  String subscriptionStatus(JsonNode co) {
    return column(
        co,
        "select s.status from subscriptions s join payments p on p.subscription_id = s.id"
            + " where p.public_id = ?");
  }

  @Test
  void successSettlesLikeAVerifiedPaymentOnlyForTheOwner() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    Caller other = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    assertThat(co.get("gatewayKey").asString()).isNotBlank();

    simulate(other, co, "SUCCESS")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    mvc.perform(
            post("/api/v1/dev/payments/" + co.get("paymentId").asString() + "/simulate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\":\"SUCCESS\"}"))
        .andExpect(status().isUnauthorized());
    call(
            post("/api/v1/dev/payments/" + co.get("paymentId").asString() + "/simulate")
                .content("{}"),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    assertThat(paymentStatus(co)).isEqualTo("CREATED");

    simulate(broker, co, "SUCCESS")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.subscription.source").value("PAID"));
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(subscriptionStatus(co)).isEqualTo("ACTIVE");
    assertThat(column(co, "select gateway_payment_id from payments where public_id = ?"))
        .isEqualTo("pay_sim_" + co.get("paymentId").asString());
    // idempotent like confirm; a late failure does not undo it
    simulate(broker, co, "SUCCESS").andExpect(status().isOk());
    simulate(broker, co, "FAILURE").andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("PAID");
  }

  @Test
  void failureMarksTheUnpaidPaymentFailedAndLeavesThePurchasePending() throws Exception {
    Caller owner = user(null, 0);
    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    simulate(owner, co, "FAILURE").andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("FAILED");
    assertThat(column(co, "select failure_reason from payments where public_id = ?"))
        .isEqualTo("PAYMENT_FAILED");
    assertThat(subscriptionStatus(co)).isEqualTo("PENDING_PAYMENT");
  }

  // QA T-031: a simulated FAILURE leaves the payment unpaid, so a later SUCCESS still settles it.
  @Test
  void successAfterFailureSettles() throws Exception {
    Caller owner = user(null, 0);
    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    simulate(owner, co, "FAILURE").andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("FAILED");
    simulate(owner, co, "SUCCESS").andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(subscriptionStatus(co)).isEqualTo("ACTIVE");
    assertThat(column(co, "select gateway_payment_id from payments where public_id = ?"))
        .isEqualTo("pay_sim_" + co.get("paymentId").asString());
  }

  // QA T-031: per-user expiry cancels only that user's stale checkout, not their fresh one.
  @Test
  void perUserExpiryCancelsOnlyTheStaleCheckoutOfTheUser() throws Exception {
    Caller owner = user(null, 0);
    JsonNode stale = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    JsonNode fresh = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    jdbc.update(
        "update payments set created_at = now(6) - interval 20 minute where public_id = ?",
        stale.get("paymentId").asString());
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.created_at = now(6) - interval 20 minute where p.public_id = ?",
        stale.get("paymentId").asString());
    assertThat(jobs.cancelStaleCheckouts(Instant.now())).isGreaterThanOrEqualTo(1);
    assertThat(paymentStatus(stale)).isEqualTo("FAILED");
    assertThat(column(stale, "select failure_reason from payments where public_id = ?"))
        .isEqualTo("CHECKOUT_EXPIRED");
    assertThat(subscriptionStatus(stale)).isEqualTo("CANCELLED");
    assertThat(paymentStatus(fresh)).isEqualTo("CREATED");
    assertThat(subscriptionStatus(fresh)).isEqualTo("PENDING_PAYMENT");
    // the fresh one still pays normally
    simulate(owner, fresh, "SUCCESS").andExpect(status().isOk());
    assertThat(paymentStatus(fresh)).isEqualTo("PAID");
  }

  // QA T-032: simulate answers the contract PaymentResult with the payment's own outcome.
  @Test
  void simulateAnswersThePaymentOutcome() throws Exception {
    Caller owner = user(null, 0);
    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    String id = co.get("paymentId").asString();
    simulate(owner, co, "FAILURE")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentId").value(id))
        .andExpect(jsonPath("$.paymentStatus").value("FAILED"))
        .andExpect(jsonPath("$.planCode").value("OWNER_EXTRA_LISTING"))
        .andExpect(jsonPath("$.subscription.source").value("FREE"))
        .andExpect(jsonPath("$.subscription.usage.featuredThisMonth").value(0));
    simulate(owner, co, "SUCCESS")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentStatus").value("PAID"))
        .andExpect(jsonPath("$.planCode").value("OWNER_EXTRA_LISTING"));
    // a late failure leaves the settled payment PAID and says so
    simulate(owner, co, "FAILURE")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentStatus").value("PAID"));
  }
}
