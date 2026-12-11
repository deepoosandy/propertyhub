package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.subscription.application.DevPaymentSimulator;
import com.propertyhub.subscription.application.SubscriptionJobs;
import com.propertyhub.subscription.web.DevPaymentController;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;

/** REQ-005 r7/r8 purchases end to end with the fake gateway (test profile, ADR-011). */
@Testcontainers(disabledWithoutDocker = true)
class PaymentIntegrationTest extends SubscriptionFixtures {

  /** application-test.yml test-only secrets. */
  private static final String KEY_SECRET = "test-only-razorpay-key-secret";

  private static final String WEBHOOK_SECRET = "test-only-razorpay-webhook-secret";

  @Autowired SubscriptionJobs jobs;
  @Autowired ApplicationContext context;

  static String hmac(String secret, String data) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
  }

  JsonNode checkout(Caller c, String body) throws Exception {
    return read(
        call(post("/api/v1/subscriptions/checkout").content(body), c)
            .andExpect(status().isCreated()));
  }

  ResultActions confirm(Caller c, JsonNode checkout, String gatewayPaymentId) throws Exception {
    String order = checkout.get("gatewayOrderId").asString();
    String body =
        """
        {"razorpayPaymentId":"%s","razorpayOrderId":"%s","razorpaySignature":"%s"}
        """
            .formatted(gatewayPaymentId, order, hmac(KEY_SECRET, order + "|" + gatewayPaymentId));
    return call(
        post("/api/v1/subscriptions/checkout/" + checkout.get("paymentId").asString() + "/confirm")
            .content(body),
        c);
  }

  ResultActions webhook(String body, String signature, String eventId) throws Exception {
    var request =
        post("/api/v1/payments/webhook/razorpay")
            .contentType(MediaType.APPLICATION_JSON)
            .header("X-Razorpay-Signature", signature)
            .content(body);
    if (eventId != null) {
      request.header("X-Razorpay-Event-Id", eventId);
    }
    return mvc.perform(request);
  }

  static String paymentEvent(String event, String orderId, String paymentId, long amount) {
    return """
    {"entity":"event","event":"%s","payload":{"payment":{"entity":{"id":"%s","order_id":"%s",
    "amount":%d,"currency":"INR","status":"captured","email":"buyer@example.com",
    "contact":"+919800000000","error_code":"BAD_REQUEST_ERROR"}}}}
    """
        .formatted(event, paymentId, orderId, amount);
  }

  String paymentStatus(JsonNode checkout) {
    return jdbc.queryForObject(
        "select status from payments where public_id = ?",
        String.class,
        checkout.get("paymentId").asString());
  }

  String subscriptionStatus(JsonNode checkout) {
    return jdbc.queryForObject(
        "select s.status from subscriptions s join payments p on p.subscription_id = s.id"
            + " where p.public_id = ?",
        String.class,
        checkout.get("paymentId").asString());
  }

  /** Outside the local profile the simulated payment does not exist (contract tag Dev). */
  @Test
  void devPaymentSimulationIsNotMappedOutsideTheLocalProfile() throws Exception {
    Caller owner = user(null, 0);
    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    call(
            post("/api/v1/dev/payments/" + co.get("paymentId").asString() + "/simulate")
                .content("{\"outcome\":\"SUCCESS\"}"),
            owner)
        .andExpect(status().isNotFound());
    assertThat(paymentStatus(co)).isEqualTo("CREATED");
    assertThat(context.getBeanNamesForType(DevPaymentController.class)).isEmpty();
    assertThat(context.getBeanNamesForType(DevPaymentSimulator.class)).isEmpty();
  }

  @Test
  void brokerBuysBusinessAndConfirmsTheCheckoutResult() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":3}");
    assertThat(co.get("result").asString()).isEqualTo("PAYMENT_REQUIRED");
    // 2499 x 3 x 0.9 = 6747.30 -> 6747; the launch-offer Pro has no credit value
    assertThat(co.get("amountPaise").asLong()).isEqualTo(674_700);
    assertThat(co.get("creditPaise").asLong()).isZero();
    assertThat(co.get("gateway").asString()).isEqualTo("RAZORPAY");
    assertThat(co.get("gatewayKey").asString()).isEqualTo("rzp_test_onlyfortests");
    assertThat(co.get("gatewayOrderId").asString())
        .isEqualTo("order_fake_" + co.get("paymentId").asString());
    assertThat(subscriptionStatus(co)).isEqualTo("PENDING_PAYMENT");
    // nothing is switched on before payment
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.source").value("LAUNCH_OFFER"));

    // tampered signature, someone else's payment
    String order = co.get("gatewayOrderId").asString();
    call(
            post("/api/v1/subscriptions/checkout/" + co.get("paymentId").asString() + "/confirm")
                .content(
                    "{\"razorpayPaymentId\":\"pay_X\",\"razorpayOrderId\":\"%s\",\"razorpaySignature\":\"%s\"}"
                        .formatted(order, hmac(KEY_SECRET, order + "|pay_Y"))),
            broker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PAYMENT_SIGNATURE_INVALID"));
    Caller other = user("VERIFIED", (Long) city[0]);
    confirm(other, co, "pay_O")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));

    String pay = "pay_" + co.get("paymentId").asString();
    confirm(broker, co, pay)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"))
        .andExpect(jsonPath("$.subscription.source").value("PAID"))
        .andExpect(jsonPath("$.subscription.plan.maxActiveListings").value(75))
        .andExpect(jsonPath("$.subscription.endsAt").exists());
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(subscriptionStatus(co)).isEqualTo("ACTIVE");
    Integer days =
        jdbc.queryForObject(
            "select timestampdiff(DAY, s.starts_at, s.ends_at) from subscriptions s join payments p"
                + " on p.subscription_id = s.id where p.public_id = ?",
            Integer.class,
            co.get("paymentId").asString());
    assertThat(days).isEqualTo(90);

    // idempotent: confirming again (or the webhook arriving later) changes nothing
    confirm(broker, co, pay).andExpect(status().isOk());
    String event = paymentEvent("payment.captured", order, pay, 674_700);
    webhook(event, hmac(WEBHOOK_SECRET, event), "evt_" + pay).andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from subscriptions where user_id = ? and status = 'ACTIVE'",
                Integer.class,
                broker.id()))
        .isEqualTo(1);
  }

  @Test
  void webhookActivatesOnceAndRejectsBadSignatures() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    String order = co.get("gatewayOrderId").asString();
    String pay = "pay_w" + co.get("paymentId").asString();
    String event = paymentEvent("payment.captured", order, pay, 99_900);
    String eventId = "evt_w" + co.get("paymentId").asString();

    webhook(event, hmac(WEBHOOK_SECRET, event + " "), eventId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WEBHOOK_SIGNATURE_INVALID"));
    webhook(event, hmac("wrong", event), eventId).andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/v1/payments/webhook/stripe")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Razorpay-Signature", hmac(WEBHOOK_SECRET, event))
                .content(event))
        .andExpect(status().isNotFound());
    assertThat(paymentStatus(co)).isEqualTo("CREATED");

    // a wrong amount is recorded but activates nothing
    String cheap = paymentEvent("payment.captured", order, pay, 100);
    webhook(cheap, hmac(WEBHOOK_SECRET, cheap), eventId + "_cheap").andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("CREATED");

    webhook(event, hmac(WEBHOOK_SECRET, event), eventId).andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(subscriptionStatus(co)).isEqualTo("ACTIVE");
    webhook(event, hmac(WEBHOOK_SECRET, event), eventId).andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from payment_webhook_events where event_id = ?",
                Integer.class,
                eventId))
        .isEqualTo(1);
    String stored =
        jdbc.queryForObject(
            "select payload from payment_webhook_events where event_id = ?", String.class, eventId);
    assertThat(stored).contains(order).doesNotContain("buyer@example.com", "+919800000000");
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.source").value("PAID"))
        .andExpect(jsonPath("$.plan.code").value("BROKER_PRO"));
  }

  @Test
  void failedPaymentLeavesThePurchasePending() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":12}");
    assertThat(co.get("amountPaise").asLong()).isEqualTo(959_000);
    String order = co.get("gatewayOrderId").asString();
    String event =
        paymentEvent("payment.failed", order, "pay_f" + co.get("paymentId").asString(), 959_000);
    webhook(event, hmac(WEBHOOK_SECRET, event), null).andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("FAILED");
    assertThat(subscriptionStatus(co)).isEqualTo("PENDING_PAYMENT");
    assertThat(
            jdbc.queryForObject(
                "select failure_reason from payments where public_id = ?",
                String.class,
                co.get("paymentId").asString()))
        .isEqualTo("BAD_REQUEST_ERROR");
    // a later successful attempt on the same order still pays it
    confirm(broker, co, "pay_g" + co.get("paymentId").asString()).andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("PAID");
  }

  @Test
  void ownerRulesAndExtraListingRaisesTheLimit() throws Exception {
    Object[] city = city();
    Caller owner = user(null, 0);
    call(
            post("/api/v1/subscriptions/checkout")
                .content("{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}"),
            owner)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_AVAILABLE"));
    call(post("/api/v1/subscriptions/checkout").content("{\"planCode\":\"OWNER_FREE\"}"), owner)
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_PURCHASABLE"));

    String first = draft(owner, (String) city[1]);
    forceActive(first);
    String second = draft(owner, (String) city[1]);
    call(post("/api/v1/properties/" + second + "/submit"), owner)
        .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"));

    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    assertThat(co.get("amountPaise").asLong()).isEqualTo(29_900);
    assertThat(co.has("billingMonths")).isFalse();
    confirm(owner, co, "pay_x" + co.get("paymentId").asString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.code").value("OWNER_FREE"))
        .andExpect(jsonPath("$.subscription.source").value("FREE"))
        .andExpect(jsonPath("$.subscription.plan.maxActiveListings").value(2));
    call(post("/api/v1/properties/" + second + "/submit"), owner)
        .andExpect(status().is2xxSuccessful());
  }

  @Test
  void featuredBoostPutsTheListingFirstInItsCitySearch() throws Exception {
    Object[] city = city();
    Caller a = user(null, 0);
    Caller b = user(null, 0);
    String older = draft(a, (String) city[1]);
    forceActive(older);
    jdbc.update(
        "update properties set published_at = now(6) - interval 2 day where public_id = ?", older);
    String newer = draft(b, (String) city[1]);
    forceActive(newer);

    JsonNode before = read(call(get("/api/v1/properties").param("city", (String) city[1]), null));
    assertThat(before.get("items").get(0).get("id").asString()).isEqualTo(newer);

    call(
            post("/api/v1/subscriptions/checkout")
                .content(
                    "{\"planCode\":\"OWNER_FEATURED\",\"propertyId\":\"%s\"}".formatted(newer)),
            a)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    JsonNode co =
        checkout(a, "{\"planCode\":\"OWNER_FEATURED\",\"propertyId\":\"%s\"}".formatted(older));
    assertThat(co.get("amountPaise").asLong()).isEqualTo(19_900);
    confirm(a, co, "pay_b" + co.get("paymentId").asString()).andExpect(status().isOk());

    JsonNode after = read(call(get("/api/v1/properties").param("city", (String) city[1]), null));
    assertThat(after.get("items").get(0).get("id").asString()).isEqualTo(older);
    assertThat(after.get("items").get(0).get("isFeatured").asBoolean()).isTrue();
    assertThat(after.get("items").get(1).get("isFeatured").asBoolean()).isFalse();
    Integer days =
        jdbc.queryForObject(
            "select timestampdiff(HOUR, now(6), featured_until) from properties where public_id = ?",
            Integer.class,
            older);
    assertThat(days).isBetween(14 * 24, 15 * 24);

    // once the period is over it is no longer featured, without any job
    jdbc.update(
        "update properties set featured_until = now(6) - interval 1 second where public_id = ?",
        older);
    JsonNode later = read(call(get("/api/v1/properties").param("city", (String) city[1]), null));
    assertThat(later.get("items").get(0).get("id").asString()).isEqualTo(newer);
  }

  @Test
  void brokerFeaturedAllowanceIsLimitedPerMonth() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]); // launch-offer Pro: 2 per month
    String[] ids = new String[3];
    for (int i = 0; i < 3; i++) {
      ids[i] = draft(broker, (String) city[1]);
      forceActive(ids[i]);
    }
    String paused = draft(broker, (String) city[1]);

    call(post("/api/v1/me/properties/" + ids[0] + "/feature"), broker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.usedThisMonth").value(1))
        .andExpect(jsonPath("$.featuredPerMonth").value(2))
        .andExpect(jsonPath("$.featuredUntil").exists());
    call(post("/api/v1/me/properties/" + ids[0] + "/feature"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ALREADY_FEATURED"));
    call(post("/api/v1/me/properties/" + paused + "/feature"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_ACTIVE"));
    call(post("/api/v1/me/properties/" + ids[1] + "/feature"), broker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.usedThisMonth").value(2));
    call(post("/api/v1/me/properties/" + ids[2] + "/feature"), broker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("FEATURED_LIMIT_REACHED"));

    Caller owner = user(null, 0);
    String own = draft(owner, (String) city[1]);
    forceActive(own);
    call(post("/api/v1/me/properties/" + own + "/feature"), owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("FEATURED_LIMIT_REACHED"));
    call(post("/api/v1/me/properties/" + ids[2] + "/feature"), owner)
        .andExpect(status().isNotFound());
  }

  @Test
  void upgradeCreditsAndLowerPlanIsScheduledThenStartsAndRenewalIsRemindedOnce() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, pro, "pay_p" + pro.get("paymentId").asString()).andExpect(status().isOk());

    // upgrade: 30 unused days less a moment -> 29 whole days: 99900 x 29 / 30 = 96570 -> 965.00
    JsonNode business = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(business.get("creditPaise").asLong()).isEqualTo(96_500);
    assertThat(business.get("amountPaise").asLong()).isEqualTo(153_400);
    confirm(broker, business, "pay_q" + business.get("paymentId").asString())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"));
    assertThat(subscriptionStatus(pro)).isEqualTo("EXPIRED");

    // lower plan: starts when Business ends
    JsonNode down = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    assertThat(down.get("creditPaise").asLong()).isZero();
    confirm(broker, down, "pay_r" + down.get("paymentId").asString())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"));
    assertThat(subscriptionStatus(down)).isEqualTo("SCHEDULED");

    // nothing lined up after the scheduled Pro: only it would be reminded, and not yet
    jobs.runRenewalReminders();
    assertThat(channels(broker.id(), "PLAN_RENEWAL_DUE")).isEmpty();

    // time passes: Business ended, the scheduled Pro is due and ends in 2 days
    String businessSub =
        "(select subscription_id from payments where public_id = '%s')"
            .formatted(business.get("paymentId").asString());
    String downSub =
        "(select subscription_id from payments where public_id = '%s')"
            .formatted(down.get("paymentId").asString());
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.starts_at = now(6) - interval 30 day, s.ends_at = now(6) - interval 1 minute"
            + " where p.public_id = ?",
        business.get("paymentId").asString());
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.starts_at = now(6) - interval 1 minute, s.ends_at = now(6) + interval 2 day"
            + " where p.public_id = ?",
        down.get("paymentId").asString());
    // effective at once, even before the job runs
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.source").value("PAID"));
    jobs.runLifecycle();
    assertThat(subscriptionStatus(business)).isEqualTo("EXPIRED");
    assertThat(subscriptionStatus(down)).isEqualTo("ACTIVE");
    assertThat(businessSub).isNotEqualTo(downSub);

    jobs.runRenewalReminders();
    jobs.runRenewalReminders();
    assertThat(channels(broker.id(), "PLAN_RENEWAL_DUE")).isEqualTo(List.of("IN_APP", "SMS"));
  }

  String paymentReason(JsonNode co) {
    return jdbc.queryForObject(
        "select failure_reason from payments where public_id = ?",
        String.class,
        co.get("paymentId").asString());
  }

  @Test
  void newUpgradeCheckoutReplacesTheOpenOneAndCreditIsSpentOnce() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, pro, "pay_s0" + pro.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode a = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    JsonNode b = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(subscriptionStatus(a)).isEqualTo("CANCELLED");
    assertThat(paymentStatus(a)).isEqualTo("FAILED");
    assertThat(paymentReason(a)).isEqualTo("CHECKOUT_REPLACED");

    // a's payment still arrives: the Pro credit is still owed, so it is applied
    confirm(broker, a, "pay_s1" + a.get("paymentId").asString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"));
    assertThat(paymentStatus(a)).isEqualTo("PAID");
    assertThat(subscriptionStatus(a)).isEqualTo("ACTIVE");

    // b relied on the same credit, now spent: captured but not applied
    confirm(broker, b, "pay_s2" + b.get("paymentId").asString()).andExpect(status().isOk());
    assertThat(paymentStatus(b)).isEqualTo("REFUND_DUE");
    assertThat(subscriptionStatus(b)).isEqualTo("CANCELLED");
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).isEqualTo(List.of("IN_APP"));
    assertThat(
            jdbc.queryForObject(
                "select count(*) from subscriptions where user_id = ? and status in ('ACTIVE', 'SCHEDULED')",
                Integer.class,
                broker.id()))
        .isEqualTo(1);
    // repeating the confirm changes nothing
    confirm(broker, b, "pay_s2" + b.get("paymentId").asString()).andExpect(status().isOk());
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).hasSize(1);
  }

  @Test
  void latePaymentAfterTheCreditShrankIsRefundDue() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, pro, "pay_l0" + pro.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode up = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(up.get("amountPaise").asLong()).isEqualTo(153_400);
    // 20 days pass before the payment arrives: only 9 unused Pro days are left to credit
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.starts_at = now(6) - interval 20 day, s.ends_at = now(6) + interval 10 day"
            + " where p.public_id = ?",
        pro.get("paymentId").asString());
    String order = up.get("gatewayOrderId").asString();
    String pay = "pay_l1" + up.get("paymentId").asString();
    String event = paymentEvent("payment.captured", order, pay, 153_400);
    webhook(event, hmac(WEBHOOK_SECRET, event), "evt_l1" + pay).andExpect(status().isOk());
    assertThat(paymentStatus(up)).isEqualTo("REFUND_DUE");
    assertThat(subscriptionStatus(up)).isEqualTo("CANCELLED");
    assertThat(subscriptionStatus(pro)).isEqualTo("ACTIVE");
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).isEqualTo(List.of("IN_APP"));
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.source").value("PAID"));
  }

  @Test
  void unpaidCheckoutExpiresAndALatePaymentIsStillApplied() throws Exception {
    Object[] city = city();
    Caller owner = user(null, 0);
    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    jobs.runLifecycle();
    assertThat(subscriptionStatus(co)).isEqualTo("PENDING_PAYMENT"); // younger than 15 min
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.created_at = now(6) - interval 16 minute,"
            + " p.created_at = now(6) - interval 16 minute where p.public_id = ?",
        co.get("paymentId").asString());
    jobs.runLifecycle();
    assertThat(subscriptionStatus(co)).isEqualTo("CANCELLED");
    assertThat(paymentStatus(co)).isEqualTo("FAILED");
    assertThat(paymentReason(co)).isEqualTo("CHECKOUT_EXPIRED");
    confirm(owner, co, "pay_t" + co.get("paymentId").asString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.maxActiveListings").value(2));
    assertThat(subscriptionStatus(co)).isEqualTo("ACTIVE");
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(city).isNotNull();
  }

  @Test
  void yearOfProUpgradedToAMonthOfBusinessGetsBonusDays() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":12}");
    confirm(broker, pro, "pay_y0" + pro.get("paymentId").asString()).andExpect(status().isOk());
    // 959000 for 360 days; 359 whole days unused -> 956300; Business month 249900
    JsonNode up = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(up.get("result").asString()).isEqualTo("ACTIVATED");
    assertThat(up.get("amountPaise").asLong()).isZero();
    assertThat(up.get("creditPaise").asLong()).isEqualTo(249_900);
    // (956300 - 249900) x 30 / 249900 = 84.8 -> 84 bonus days
    assertThat(up.get("bonusDays").asInt()).isEqualTo(84);
    Integer days =
        jdbc.queryForObject(
            "select timestampdiff(DAY, starts_at, ends_at) from subscriptions"
                + " where user_id = ? and status = 'ACTIVE'",
            Integer.class,
            broker.id());
    assertThat(days).isEqualTo(114);
    assertThat(subscriptionStatus(pro)).isEqualTo("EXPIRED");
  }

  @Test
  void webhookWithAnotherCurrencyActivatesNothing() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    String order = co.get("gatewayOrderId").asString();
    String pay = "pay_c" + co.get("paymentId").asString();
    String usd = paymentEvent("payment.captured", order, pay, 99_900).replace("\"INR\"", "\"USD\"");
    webhook(usd, hmac(WEBHOOK_SECRET, usd), "evt_c" + pay).andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("CREATED");
    assertThat(subscriptionStatus(co)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void upgradePaidJustAfterADayBoundaryOfTheOldPlanStillActivates() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, pro, "pay_db0" + pro.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode up = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(up.get("creditPaise").asLong()).isEqualTo(96_500);
    // a day boundary passes before the payment: 28 whole days left -> 93200 (3300 short)
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.starts_at = s.starts_at - interval 1 day, s.ends_at = s.ends_at - interval 1 day"
            + " where p.public_id = ?",
        pro.get("paymentId").asString());
    confirm(broker, up, "pay_db1" + up.get("paymentId").asString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"));
    assertThat(paymentStatus(up)).isEqualTo("PAID");
    assertThat(
            jdbc.queryForObject(
                "select credit_paise from payments where public_id = ?",
                Long.class,
                up.get("paymentId").asString()))
        .isEqualTo(93_200);
    assertThat(subscriptionStatus(pro)).isEqualTo("EXPIRED");
  }

  @Test
  void twoCancelledCheckoutsConfirmedInParallelNeverOverlap() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode a = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    JsonNode b = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    jdbc.update(
        "update subscriptions set created_at = now(6) - interval 16 minute where user_id = ?",
        broker.id());
    jdbc.update(
        "update payments set created_at = now(6) - interval 16 minute where user_id = ?",
        broker.id());
    jobs.runLifecycle();
    assertThat(subscriptionStatus(a)).isEqualTo("CANCELLED");
    assertThat(subscriptionStatus(b)).isEqualTo("CANCELLED");

    java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.ExecutorService pool =
        java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var fa =
          pool.submit(() -> {
            start.await();
            return confirm(broker, a, "pay_pa" + a.get("paymentId").asString())
                .andReturn()
                .getResponse()
                .getStatus();
          });
      var fb =
          pool.submit(() -> {
            start.await();
            return confirm(broker, b, "pay_pb" + b.get("paymentId").asString())
                .andReturn()
                .getResponse()
                .getStatus();
          });
      start.countDown();
      assertThat(fa.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
      assertThat(fb.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
    } finally {
      pool.shutdownNow();
    }
    List<java.util.Map<String, Object>> rows =
        jdbc.queryForList(
            "select status, starts_at, ends_at from subscriptions where user_id = ?"
                + " and status in ('ACTIVE', 'SCHEDULED') order by starts_at",
            broker.id());
    assertThat(rows).hasSize(2);
    assertThat(rows.get(0).get("status")).isEqualTo("ACTIVE");
    assertThat(rows.get(1).get("status")).isEqualTo("SCHEDULED");
    assertThat(rows.get(1).get("starts_at")).isEqualTo(rows.get(0).get("ends_at"));
  }
}
