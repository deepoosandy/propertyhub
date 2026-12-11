package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.subscription.application.SubscriptionJobs;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;

/** QA T-027b: REQ-005 r7/r8 purchase edge cases not covered by PaymentIntegrationTest. */
@Testcontainers(disabledWithoutDocker = true)
class PaymentEdgeCasesIntegrationTest extends SubscriptionFixtures {

  private static final String KEY_SECRET = "test-only-razorpay-key-secret";
  private static final String WEBHOOK_SECRET = "test-only-razorpay-webhook-secret";

  @Autowired SubscriptionJobs jobs;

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

  ResultActions confirm(Caller c, JsonNode co, String order, String payId, String signedOrder)
      throws Exception {
    String body =
        """
        {"razorpayPaymentId":"%s","razorpayOrderId":"%s","razorpaySignature":"%s"}
        """
            .formatted(payId, order, hmac(KEY_SECRET, signedOrder + "|" + payId));
    return call(
        post("/api/v1/subscriptions/checkout/" + co.get("paymentId").asString() + "/confirm")
            .content(body),
        c);
  }

  ResultActions confirm(Caller c, JsonNode co, String payId) throws Exception {
    String order = co.get("gatewayOrderId").asString();
    return confirm(c, co, order, payId, order);
  }

  ResultActions webhook(String body, String signature, String eventId) throws Exception {
    var request =
        post("/api/v1/payments/webhook/razorpay")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    if (signature != null) {
      request.header("X-Razorpay-Signature", signature);
    }
    if (eventId != null) {
      request.header("X-Razorpay-Event-Id", eventId);
    }
    return mvc.perform(request);
  }

  static String event(String type, String orderId, String paymentId, long amount) {
    return """
    {"entity":"event","event":"%s","payload":{"payment":{"entity":{"id":"%s","order_id":"%s",
    "amount":%d,"currency":"INR","error_code":"BAD_REQUEST_ERROR"}}}}
    """
        .formatted(type, paymentId, orderId, amount);
  }

  String col(String column, JsonNode co) {
    return jdbc.queryForObject(
        "select s."
            + column
            + " from subscriptions s join payments p on p.subscription_id = s.id"
            + " where p.public_id = ?",
        String.class,
        co.get("paymentId").asString());
  }

  String paymentStatus(JsonNode co) {
    return jdbc.queryForObject(
        "select status from payments where public_id = ?",
        String.class,
        co.get("paymentId").asString());
  }

  void setPeriod(JsonNode co, String startsAt, String endsAt) {
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id set s.starts_at = "
            + startsAt
            + ", s.ends_at = "
            + endsAt
            + " where p.public_id = ?",
        co.get("paymentId").asString());
  }

  @Test
  void confirmRejectsAnotherOrdersSignatureAndWebhookNeedsTheSignatureHeader() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode a = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    JsonNode b = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    String orderB = b.get("gatewayOrderId").asString();
    // a valid Razorpay signature of order B cannot pay payment A
    confirm(broker, a, orderB, "pay_x1" + a.get("paymentId").asString(), orderB)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PAYMENT_SIGNATURE_INVALID"));
    // signature over the ids in the wrong order
    String orderA = a.get("gatewayOrderId").asString();
    String payA = "pay_x2" + a.get("paymentId").asString();
    call(
            post("/api/v1/subscriptions/checkout/" + a.get("paymentId").asString() + "/confirm")
                .content(
                    "{\"razorpayPaymentId\":\"%s\",\"razorpayOrderId\":\"%s\",\"razorpaySignature\":\"%s\"}"
                        .formatted(payA, orderA, hmac(KEY_SECRET, payA + "|" + orderA))),
            broker)
        .andExpect(status().isBadRequest());
    // unknown payment id
    call(
            post("/api/v1/subscriptions/checkout/01JZZZZZZZZZZZZZZZZZZZZZZZ/confirm")
                .content(
                    "{\"razorpayPaymentId\":\"p\",\"razorpayOrderId\":\"o\",\"razorpaySignature\":\"s\"}"),
            broker)
        .andExpect(status().isNotFound());
    // no login
    call(
            post("/api/v1/subscriptions/checkout/" + a.get("paymentId").asString() + "/confirm")
                .content(
                    "{\"razorpayPaymentId\":\"p\",\"razorpayOrderId\":\"o\",\"razorpaySignature\":\"s\"}"),
            null)
        .andExpect(status().isUnauthorized());

    String captured = event("payment.captured", orderA, payA, 99_900);
    webhook(captured, null, "evt_nosig_" + a.get("paymentId").asString())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WEBHOOK_SIGNATURE_INVALID"));
    assertThat(paymentStatus(a)).isEqualTo("CREATED");
    assertThat(paymentStatus(b)).isEqualTo("CREATED");
    assertThat(col("status", a)).isEqualTo("PENDING_PAYMENT");
  }

  @Test
  void capturedThenLateFailedEventKeepsThePaymentPaid() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    String order = co.get("gatewayOrderId").asString();
    String id = co.get("paymentId").asString();
    String captured = event("payment.captured", order, "pay_ok" + id, 99_900);
    webhook(captured, hmac(WEBHOOK_SECRET, captured), "evt_c" + id).andExpect(status().isOk());
    // an earlier failed attempt delivered late, under another event id
    String failed = event("payment.failed", order, "pay_bad" + id, 99_900);
    webhook(failed, hmac(WEBHOOK_SECRET, failed), "evt_f" + id).andExpect(status().isOk());
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(col("status", co)).isEqualTo("ACTIVE");
    assertThat(
            jdbc.queryForObject(
                "select gateway_payment_id from payments where public_id = ?", String.class, id))
        .isEqualTo("pay_ok" + id);
  }

  @Test
  void confirmAndWebhookRacingActivateOnce() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    String order = co.get("gatewayOrderId").asString();
    String pay = "pay_race" + co.get("paymentId").asString();
    String captured = event("payment.captured", order, pay, 249_900);
    String sig = hmac(WEBHOOK_SECRET, captured);
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<Integer> viaConfirm =
          pool.submit(() -> {
            start.await();
            return confirm(broker, co, pay).andReturn().getResponse().getStatus();
          });
      Future<Integer> viaWebhook =
          pool.submit(() -> {
            start.await();
            return webhook(captured, sig, "evt_race" + co.get("paymentId").asString())
                .andReturn()
                .getResponse()
                .getStatus();
          });
      start.countDown();
      assertThat(viaConfirm.get(30, TimeUnit.SECONDS)).isEqualTo(200);
      assertThat(viaWebhook.get(30, TimeUnit.SECONDS)).isEqualTo(200);
    } finally {
      pool.shutdownNow();
    }
    assertThat(paymentStatus(co)).isEqualTo("PAID");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from subscriptions where user_id = ? and status = 'ACTIVE'",
                Integer.class,
                broker.id()))
        .isEqualTo(1);
    Integer days =
        jdbc.queryForObject(
            "select timestampdiff(DAY, s.starts_at, s.ends_at) from subscriptions s"
                + " where s.user_id = ? and s.status = 'ACTIVE'",
            Integer.class,
            broker.id());
    assertThat(days).isEqualTo(30);
  }

  @Test
  void audienceKindAndTargetRules() throws Exception {
    Object[] city = city();
    Caller pending = user("PENDING", (Long) city[0]);
    call(
            post("/api/v1/subscriptions/checkout")
                .content("{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}"),
            pending)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PLAN_NOT_AVAILABLE"));
    Caller broker = user("VERIFIED", (Long) city[0]);
    // a verified broker cannot buy owner add-ons
    call(
            post("/api/v1/subscriptions/checkout")
                .content("{\"planCode\":\"OWNER_EXTRA_LISTING\"}"),
            broker)
        .andExpect(status().isForbidden());
    // billingMonths: only 1, 3, 12 and only for a PLAN
    call(
            post("/api/v1/subscriptions/checkout")
                .content("{\"planCode\":\"BROKER_PRO\",\"billingMonths\":6}"),
            broker)
        .andExpect(status().is4xxClientError());
    call(post("/api/v1/subscriptions/checkout").content("{\"planCode\":\"BROKER_PRO\"}"), broker)
        .andExpect(status().is4xxClientError());
    Caller owner = user(null, 0);
    call(
            post("/api/v1/subscriptions/checkout")
                .content("{\"planCode\":\"OWNER_EXTRA_LISTING\",\"billingMonths\":1}"),
            owner)
        .andExpect(status().is4xxClientError());
    String draft = draft(owner, (String) city[1]);
    call(
            post("/api/v1/subscriptions/checkout")
                .content(
                    "{\"planCode\":\"OWNER_EXTRA_LISTING\",\"propertyId\":\"%s\"}"
                        .formatted(draft)),
            owner)
        .andExpect(status().is4xxClientError());
    call(post("/api/v1/subscriptions/checkout").content("{\"planCode\":\"OWNER_FEATURED\"}"), owner)
        .andExpect(status().is4xxClientError());
    // own listing that is not ACTIVE
    call(
            post("/api/v1/subscriptions/checkout")
                .content(
                    "{\"planCode\":\"OWNER_FEATURED\",\"propertyId\":\"%s\"}".formatted(draft)),
            owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_ACTIVE"));
    call(post("/api/v1/subscriptions/checkout").content("{\"planCode\":\"NO_SUCH_PLAN\"}"), owner)
        .andExpect(status().isNotFound());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from subscriptions where user_id in (?, ?, ?)",
                Integer.class,
                pending.id(),
                broker.id(),
                owner.id()))
        .isZero();
  }

  @Test
  void samePlanExtendsChainAndUpgradeCreditsTheWholeChain() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode first = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, first, "pay_e1" + first.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode second = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    assertThat(second.get("creditPaise").asLong()).isZero();
    assertThat(second.get("amountPaise").asLong()).isEqualTo(99_900);
    confirm(broker, second, "pay_e2" + second.get("paymentId").asString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.subscription.source").value("PAID"))
        .andExpect(jsonPath("$.subscription.endsAt").exists());
    assertThat(col("status", second)).isEqualTo("SCHEDULED");
    assertThat(col("starts_at", second)).isEqualTo(col("ends_at", first));

    // upgrade: the running Pro (29 unused whole days) and its extension (30 days) are credited
    // 99900 x 29 / 30 = 96570 + 99900 = 196470 -> 1964.00
    JsonNode up = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(up.get("creditPaise").asLong()).isEqualTo(196_400);
    assertThat(up.get("amountPaise").asLong()).isEqualTo(53_500);
    confirm(broker, up, "pay_e3" + up.get("paymentId").asString())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"));
    assertThat(col("status", first)).isEqualTo("EXPIRED");
    assertThat(col("status", second)).isEqualTo("CANCELLED");
  }

  @Test
  void fullyCreditedUpgradeActivatesWithoutAPayment() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":3}");
    assertThat(pro.get("amountPaise").asLong()).isEqualTo(269_700); // 999 x 3 x 0.9 = 2697.30
    confirm(broker, pro, "pay_fc" + pro.get("paymentId").asString()).andExpect(status().isOk());
    int paymentsBefore =
        jdbc.queryForObject(
            "select count(*) from payments where user_id = ?", Integer.class, broker.id());

    JsonNode up = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(up.get("result").asString()).isEqualTo("ACTIVATED");
    assertThat(up.get("amountPaise").asLong()).isZero();
    assertThat(up.get("creditPaise").asLong()).isEqualTo(249_900);
    assertThat(up.has("paymentId") && !up.get("paymentId").isNull()).isFalse();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from payments where user_id = ?", Integer.class, broker.id()))
        .isEqualTo(paymentsBefore);
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_BUSINESS"))
        .andExpect(jsonPath("$.source").value("PAID"));
    assertThat(col("status", pro)).isEqualTo("EXPIRED");
  }

  /**
   * Upgrade credit is quoted at checkout and not re-checked at activation: two open Business
   * checkouts both credit the same Pro, so the Pro's value is credited twice.
   */
  @Test
  void upgradeCreditCannotBeSpentTwiceByTwoOpenCheckouts() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, pro, "pay_d0" + pro.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode a = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    JsonNode b = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    confirm(broker, a, "pay_d1" + a.get("paymentId").asString()).andExpect(status().isOk());
    confirm(broker, b, "pay_d2" + b.get("paymentId").asString()).andExpect(status().isOk());
    Long credited =
        jdbc.queryForObject(
            "select coalesce(sum(credit_paise), 0) from payments where user_id = ? and status = 'PAID'",
            Long.class,
            broker.id());
    assertThat(credited)
        .as("credit granted for one 999-rupee Pro month")
        .isLessThanOrEqualTo(99_900L);
  }

  @Test
  void extraListingSlotLastsItsPeriodOnly() throws Exception {
    Caller owner = user(null, 0);
    JsonNode co = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    confirm(owner, co, "pay_xl" + co.get("paymentId").asString())
        .andExpect(jsonPath("$.subscription.plan.maxActiveListings").value(2));
    Integer days =
        jdbc.queryForObject(
            "select timestampdiff(DAY, s.starts_at, s.ends_at) from subscriptions s join payments p"
                + " on p.subscription_id = s.id where p.public_id = ?",
            Integer.class,
            co.get("paymentId").asString());
    assertThat(days).isEqualTo(90);
    setPeriod(co, "now(6) - interval 90 day", "now(6) - interval 1 second");
    call(get("/api/v1/me/subscription"), owner)
        .andExpect(jsonPath("$.plan.code").value("OWNER_FREE"))
        .andExpect(jsonPath("$.plan.maxActiveListings").value(1));
  }

  @Test
  void secondFeaturedBoostExtendsTheFeaturedPeriod() throws Exception {
    Object[] city = city();
    Caller owner = user(null, 0);
    String listing = draft(owner, (String) city[1]);
    forceActive(listing);
    for (String p : List.of("pay_fb1", "pay_fb2")) {
      JsonNode co =
          checkout(
              owner, "{\"planCode\":\"OWNER_FEATURED\",\"propertyId\":\"%s\"}".formatted(listing));
      confirm(owner, co, p + co.get("paymentId").asString()).andExpect(status().isOk());
    }
    Integer hours =
        jdbc.queryForObject(
            "select timestampdiff(HOUR, now(6), featured_until) from properties where public_id = ?",
            Integer.class,
            listing);
    assertThat(hours).isBetween(29 * 24, 30 * 24);
    // a broker cannot buy the owner boost
    Caller broker = user("VERIFIED", (Long) city[0]);
    String own = draft(broker, (String) city[1]);
    forceActive(own);
    call(
            post("/api/v1/subscriptions/checkout")
                .content("{\"planCode\":\"OWNER_FEATURED\",\"propertyId\":\"%s\"}".formatted(own)),
            broker)
        .andExpect(status().isForbidden());
  }

  @Test
  void brokerAllowanceCountsOnlyThisMonthsUses() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]); // launch-offer Pro: 2 per month
    String listing = draft(broker, (String) city[1]);
    forceActive(listing);
    long propertyId =
        jdbc.queryForObject("select id from properties where public_id = ?", Long.class, listing);
    // two uses last month (IST) do not count against this month
    jdbc.update(
        "insert into featured_uses (user_id, property_id, month) values (?, ?, ?), (?, ?, ?)",
        broker.id(),
        propertyId,
        "2020-01-01",
        broker.id(),
        propertyId + 1_000_000,
        "2020-01-01");
    call(post("/api/v1/me/properties/" + listing + "/feature"), broker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.usedThisMonth").value(1));
    // once its featured period lapsed it may be featured again in the same month without a new use
    jdbc.update(
        "update properties set featured_until = now(6) - interval 1 second where id = ?",
        propertyId);
    call(post("/api/v1/me/properties/" + listing + "/feature"), broker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.usedThisMonth").value(1));
  }

  @Test
  void renewalReminderOnlyForAPaidPlanEndingWithinThreeDaysWithNothingAfterIt() throws Exception {
    Object[] city = city();
    Caller launch = user("VERIFIED", (Long) city[0]);
    Caller owner = user(null, 0);
    JsonNode extra = checkout(owner, "{\"planCode\":\"OWNER_EXTRA_LISTING\"}");
    confirm(owner, extra, "pay_rx" + extra.get("paymentId").asString()).andExpect(status().isOk());
    setPeriod(extra, "now(6) - interval 88 day", "now(6) + interval 2 day");

    Caller paid = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(paid, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(paid, pro, "pay_rp" + pro.get("paymentId").asString()).andExpect(status().isOk());
    setPeriod(pro, "now(6) - interval 26 day", "now(6) + interval 4 day");

    Caller renewed = user("VERIFIED", (Long) city[0]);
    JsonNode r1 = checkout(renewed, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(renewed, r1, "pay_ra" + r1.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode r2 = checkout(renewed, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(renewed, r2, "pay_rb" + r2.get("paymentId").asString()).andExpect(status().isOk());
    setPeriod(r1, "now(6) - interval 28 day", "now(6) + interval 2 day");
    setPeriod(r2, "now(6) + interval 2 day", "now(6) + interval 32 day");

    jobs.runRenewalReminders();
    assertThat(channels(launch.id(), "PLAN_RENEWAL_DUE")).isEmpty();
    assertThat(channels(owner.id(), "PLAN_RENEWAL_DUE")).isEmpty();
    assertThat(channels(paid.id(), "PLAN_RENEWAL_DUE")).isEmpty(); // 4 days left: not yet
    assertThat(channels(renewed.id(), "PLAN_RENEWAL_DUE")).isEmpty(); // already renewed

    setPeriod(pro, "now(6) - interval 27 day", "now(6) + interval 3 day - interval 1 minute");
    jobs.runRenewalReminders();
    jobs.runRenewalReminders();
    assertThat(channels(paid.id(), "PLAN_RENEWAL_DUE")).isEqualTo(List.of("IN_APP", "SMS"));
  }
}
