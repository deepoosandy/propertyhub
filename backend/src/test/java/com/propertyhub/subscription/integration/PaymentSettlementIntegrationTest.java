package com.propertyhub.subscription.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.subscription.application.SubscriptionJobs;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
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

/**
 * QA T-027b fix rounds 1-2 (REQ-005 r8 A-C): credit decided at confirmation with a tolerance,
 * REFUND_DUE, checkout expiry, bonus days, per-user lock.
 */
@Testcontainers(disabledWithoutDocker = true)
class PaymentSettlementIntegrationTest extends SubscriptionFixtures {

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

  ResultActions confirm(Caller c, JsonNode co, String payId) throws Exception {
    String order = co.get("gatewayOrderId").asString();
    String body =
        """
        {"razorpayPaymentId":"%s","razorpayOrderId":"%s","razorpaySignature":"%s"}
        """
            .formatted(payId, order, hmac(KEY_SECRET, order + "|" + payId));
    return call(
        post("/api/v1/subscriptions/checkout/" + co.get("paymentId").asString() + "/confirm")
            .content(body),
        c);
  }

  ResultActions captured(JsonNode co, String payId, long amount, String eventId) throws Exception {
    String body =
        """
        {"entity":"event","event":"payment.captured","payload":{"payment":{"entity":{"id":"%s",
        "order_id":"%s","amount":%d,"currency":"INR"}}}}
        """
            .formatted(payId, co.get("gatewayOrderId").asString(), amount);
    return mvc.perform(
        post("/api/v1/payments/webhook/razorpay")
            .contentType(MediaType.APPLICATION_JSON)
            .header("X-Razorpay-Signature", hmac(WEBHOOK_SECRET, body))
            .header("X-Razorpay-Event-Id", eventId)
            .content(body));
  }

  String pay(JsonNode co, String column) {
    return jdbc.queryForObject(
        "select " + column + " from payments where public_id = ?",
        String.class,
        co.get("paymentId").asString());
  }

  String sub(JsonNode co, String column) {
    return jdbc.queryForObject(
        "select s."
            + column
            + " from subscriptions s join payments p on p.subscription_id = s.id"
            + " where p.public_id = ?",
        String.class,
        co.get("paymentId").asString());
  }

  int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
  }

  /** Moves a running purchase so it has {@code unusedHours} left of its 30 days. */
  void leftHours(JsonNode co, int unusedHours) {
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.ends_at = now(6) + interval ? hour,"
            + " s.starts_at = now(6) + interval ? hour - interval 30 day where p.public_id = ?",
        unusedHours,
        unusedHours,
        co.get("paymentId").asString());
  }

  void age(JsonNode co, int minutes) {
    jdbc.update(
        "update payments set created_at = now(6) - interval ? minute where public_id = ?",
        minutes,
        co.get("paymentId").asString());
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.created_at = now(6) - interval ? minute where p.public_id = ?",
        minutes,
        co.get("paymentId").asString());
  }

  Caller proBroker(String tag) throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    confirm(broker, pro, "pay_" + tag + pro.get("paymentId").asString()).andExpect(status().isOk());
    return broker;
  }

  JsonNode proOf(Caller broker) {
    String id =
        jdbc.queryForObject(
            "select p.public_id from payments p join subscriptions s on s.id = p.subscription_id"
                + " where p.user_id = ? and s.status = 'ACTIVE'",
            String.class,
            broker.id());
    return json.createObjectNode().put("paymentId", id);
  }

  @Test
  void latePaymentAfterExpiryStillActivatesWhenItCoversThePrice() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    age(co, 20);
    jobs.cancelStaleCheckouts(Instant.now());
    assertThat(pay(co, "status")).isEqualTo("FAILED");
    assertThat(pay(co, "failure_reason")).isEqualTo("CHECKOUT_EXPIRED");
    assertThat(sub(co, "status")).isEqualTo("CANCELLED");
    // a fresh checkout is not touched by the job
    JsonNode fresh =
        checkout(
            user("VERIFIED", (Long) city[0]), "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    jobs.cancelStaleCheckouts(Instant.now());
    assertThat(pay(fresh, "status")).isEqualTo("CREATED");

    confirm(broker, co, "pay_late" + co.get("paymentId").asString())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentStatus").value("PAID"))
        .andExpect(jsonPath("$.planCode").value("BROKER_PRO"))
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.subscription.source").value("PAID"));
    assertThat(pay(co, "status")).isEqualTo("PAID");
    assertThat(sub(co, "status")).isEqualTo("ACTIVE");
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).isEmpty();
  }

  @Test
  void lateUnderpaidUpgradeIsRefundDueOnceAndNeverActivates() throws Exception {
    Caller broker = proBroker("u0");
    JsonNode pro = proOf(broker);
    JsonNode up = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    assertThat(up.get("amountPaise").asLong()).isEqualTo(153_400);
    age(up, 20);
    jobs.cancelStaleCheckouts(Instant.now());
    leftHours(pro, 10 * 24); // credit shrank to ~9 days: 153400 + 29900 + tolerance < 249900
    String payId = "pay_u1" + up.get("paymentId").asString();

    confirm(broker, up, payId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentStatus").value("REFUND_DUE"))
        .andExpect(jsonPath("$.planCode").value("BROKER_BUSINESS"))
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_PRO"));
    assertThat(pay(up, "status")).isEqualTo("REFUND_DUE");
    assertThat(sub(up, "status")).isEqualTo("CANCELLED");
    assertThat(sub(pro, "status")).isEqualTo("ACTIVE");
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).isEqualTo(List.of("IN_APP"));

    // replays through either path change nothing and notify nothing more
    confirm(broker, up, payId).andExpect(status().isOk());
    captured(up, payId, 153_400, "evt_u1" + up.get("paymentId").asString())
        .andExpect(status().isOk());
    captured(up, payId, 153_400, "evt_u2" + up.get("paymentId").asString())
        .andExpect(status().isOk());
    jobs.runLifecycle();
    assertThat(pay(up, "status")).isEqualTo("REFUND_DUE");
    assertThat(sub(up, "status")).isEqualTo("CANCELLED");
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).isEqualTo(List.of("IN_APP"));
    assertThat(
            count(
                "select count(*) from subscriptions s join plans p on p.id = s.plan_id"
                    + " where s.user_id = ? and p.code = 'BROKER_BUSINESS' and s.status in"
                    + " ('ACTIVE','SCHEDULED')",
                broker.id()))
        .isZero();
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.plan.code").value("BROKER_PRO"));
  }

  /**
   * Tolerance = 100 + one day of Pro (99900 / 30 = 3330) = 3430. Paid 153400 needs credit >= 93070:
   * 28 unused days give 93200 (inside), 27 give 89900 (outside).
   */
  @Test
  void creditToleranceBoundary() throws Exception {
    Caller inside = proBroker("t0");
    JsonNode upIn = checkout(inside, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    leftHours(proOf(inside), 28 * 24 + 1);
    confirm(inside, upIn, "pay_t1" + upIn.get("paymentId").asString())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_BUSINESS"));
    assertThat(pay(upIn, "status")).isEqualTo("PAID");
    assertThat(sub(upIn, "status")).isEqualTo("ACTIVE");
    assertThat(channels(inside.id(), "PAYMENT_REFUND_DUE")).isEmpty();

    Caller outside = proBroker("t2");
    JsonNode upOut = checkout(outside, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    leftHours(proOf(outside), 27 * 24 + 1);
    confirm(outside, upOut, "pay_t3" + upOut.get("paymentId").asString())
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_PRO"));
    assertThat(pay(upOut, "status")).isEqualTo("REFUND_DUE");
    assertThat(channels(outside.id(), "PAYMENT_REFUND_DUE")).isEqualTo(List.of("IN_APP"));
  }

  /** Pro 12 months: 959000 x 359 / 360 -> 956300 credit; 706400 left x 30 / 249900 = 84 days. */
  @Test
  void leftoverCreditBecomesBonusDays() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode pro = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":12}");
    confirm(broker, pro, "pay_b0" + pro.get("paymentId").asString()).andExpect(status().isOk());
    JsonNode up =
        read(
            call(
                    post("/api/v1/subscriptions/checkout")
                        .content("{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}"),
                    broker)
                .andExpect(status().is2xxSuccessful()));
    assertThat(up.get("result").asString()).isEqualTo("ACTIVATED");
    assertThat(up.get("amountPaise").asLong()).isZero();
    assertThat(up.get("bonusDays").asInt()).isEqualTo(84);
    Integer days =
        jdbc.queryForObject(
            "select timestampdiff(DAY, s.starts_at, s.ends_at) from subscriptions s join plans p"
                + " on p.id = s.plan_id where s.user_id = ? and p.code = 'BROKER_BUSINESS'",
            Integer.class,
            broker.id());
    assertThat(days).isEqualTo(30 + 84);
  }

  @Test
  void replayForAnAlreadyPaidPaymentStaysPaidWithoutNotice() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    String payId = "pay_r0" + co.get("paymentId").asString();
    confirm(broker, co, payId).andExpect(status().isOk());
    String endsAt = sub(co, "ends_at");
    confirm(broker, co, payId).andExpect(status().isOk());
    captured(co, payId, 99_900, "evt_r1" + co.get("paymentId").asString())
        .andExpect(status().isOk());
    captured(co, payId, 99_900, "evt_r2" + co.get("paymentId").asString())
        .andExpect(status().isOk());
    assertThat(pay(co, "status")).isEqualTo("PAID");
    assertThat(sub(co, "status")).isEqualTo("ACTIVE");
    assertThat(sub(co, "ends_at")).isEqualTo(endsAt);
    assertThat(channels(broker.id(), "PAYMENT_REFUND_DUE")).isEmpty();
  }

  /** A user with no subscription_accounts row: parallel checkouts, then parallel confirms. */
  @Test
  void firstPurchasesInParallelLockWithoutARowAndNeverOverlap() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    assertThat(count("select count(*) from subscription_accounts where user_id = ?", broker.id()))
        .isZero();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      CountDownLatch go = new CountDownLatch(1);
      Future<JsonNode> f1 =
          pool.submit(() -> {
            go.await();
            return checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
          });
      Future<JsonNode> f2 =
          pool.submit(() -> {
            go.await();
            return checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
          });
      go.countDown();
      JsonNode a = f1.get(30, TimeUnit.SECONDS);
      JsonNode b = f2.get(30, TimeUnit.SECONDS);
      assertThat(count("select count(*) from subscription_accounts where user_id = ?", broker.id()))
          .isEqualTo(1);

      CountDownLatch go2 = new CountDownLatch(1);
      Future<Integer> c1 =
          pool.submit(() -> {
            go2.await();
            return confirm(broker, a, "pay_pa" + a.get("paymentId").asString())
                .andReturn()
                .getResponse()
                .getStatus();
          });
      Future<Integer> c2 =
          pool.submit(() -> {
            go2.await();
            return confirm(broker, b, "pay_pb" + b.get("paymentId").asString())
                .andReturn()
                .getResponse()
                .getStatus();
          });
      go2.countDown();
      assertThat(c1.get(30, TimeUnit.SECONDS)).isEqualTo(200);
      assertThat(c2.get(30, TimeUnit.SECONDS)).isEqualTo(200);
    } finally {
      pool.shutdownNow();
    }
    List<String> statuses =
        jdbc.queryForList(
            "select status from subscriptions where user_id = ? order by starts_at",
            String.class,
            broker.id());
    assertThat(statuses).containsExactly("ACTIVE", "SCHEDULED");
    assertThat(
            count(
                "select count(*) from subscriptions a join subscriptions b on a.user_id = b.user_id"
                    + " and a.id < b.id where a.user_id = ? and a.starts_at < b.ends_at"
                    + " and b.starts_at < a.ends_at",
                broker.id()))
        .isZero();
    assertThat(
            count(
                "select count(*) from payments where user_id = ? and status = 'PAID'", broker.id()))
        .isEqualTo(2);
  }

  // ---- T-032: payment status poll, featuredThisMonth, lastPaid, featuredUntil

  @Test
  void paymentPollShowsAWebhookSettledPaymentOnlyToItsOwner() throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]);
    Caller other = user("VERIFIED", (Long) city[0]);
    JsonNode co = checkout(broker, "{\"planCode\":\"BROKER_PRO\",\"billingMonths\":1}");
    String path = "/api/v1/subscriptions/payments/" + co.get("paymentId").asString();
    call(get(path), broker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentId").value(co.get("paymentId").asString()))
        .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
        .andExpect(jsonPath("$.planCode").value("BROKER_PRO"))
        .andExpect(jsonPath("$.subscription.source").value("LAUNCH_OFFER"));

    String payId = "pay_poll" + co.get("paymentId").asString();
    captured(co, payId, co.get("amountPaise").asLong(), "evt_poll" + co.get("paymentId").asString())
        .andExpect(status().isOk());
    call(get(path), broker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentStatus").value("PAID"))
        .andExpect(jsonPath("$.subscription.plan.code").value("BROKER_PRO"))
        .andExpect(jsonPath("$.subscription.source").value("PAID"));

    call(get(path), other)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    call(get("/api/v1/subscriptions/payments/01JZZZZZZZZZZZZZZZZZZZZZZZ"), broker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    assertThat(pay(co, "status")).isEqualTo("PAID");
  }

  @Test
  void featuredThisMonthIsTheAllowanceCountAndFeaturedUntilShowsOnlyWhileFeatured()
      throws Exception {
    Object[] city = city();
    Caller broker = user("VERIFIED", (Long) city[0]); // launch-offer Pro: 2 per month
    String listing = draft(broker, (String) city[1]);
    forceActive(listing);
    long propertyId =
        jdbc.queryForObject("select id from properties where public_id = ?", Long.class, listing);
    jdbc.update(
        "insert into featured_uses (user_id, property_id, month) values (?, ?, ?)",
        broker.id(),
        propertyId + 1_000_000,
        "2020-01-01");
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.usage.featuredThisMonth").value(0));
    call(get("/api/v1/properties/" + listing), null)
        .andExpect(jsonPath("$.isFeatured").value(false))
        .andExpect(jsonPath("$.featuredUntil").doesNotExist());

    JsonNode feature =
        read(
            call(post("/api/v1/me/properties/" + listing + "/feature"), broker)
                .andExpect(status().isOk()));
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(
            jsonPath("$.usage.featuredThisMonth").value(feature.get("usedThisMonth").asLong()))
        .andExpect(jsonPath("$.usage.featuredThisMonth").value(1));
    JsonNode search = read(call(get("/api/v1/properties").param("city", (String) city[1]), null));
    JsonNode item = search.get("items").get(0);
    assertThat(item.get("id").asString()).isEqualTo(listing);
    assertThat(Instant.parse(item.get("featuredUntil").asString()))
        .isEqualTo(Instant.parse(feature.get("featuredUntil").asString()));
    call(get("/api/v1/properties/" + listing), null)
        .andExpect(jsonPath("$.isFeatured").value(true))
        .andExpect(jsonPath("$.featuredUntil").exists());

    jdbc.update(
        "update properties set featured_until = now(6) - interval 1 second where id = ?",
        propertyId);
    JsonNode later = read(call(get("/api/v1/properties").param("city", (String) city[1]), null));
    assertThat(later.get("items").get(0).has("featuredUntil")).isFalse();
    call(get("/api/v1/properties/" + listing), null)
        .andExpect(jsonPath("$.featuredUntil").doesNotExist());
    // the use still counts for this month
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.usage.featuredThisMonth").value(1));
  }

  @Test
  void lastPaidOnlyForAPaidPlanThatEndedWithinThirtyDaysWhileNoneRuns() throws Exception {
    Caller broker = proBroker("lp");
    JsonNode pro = proOf(broker);
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.source").value("PAID"))
        .andExpect(jsonPath("$.lastPaid").doesNotExist());

    leftHours(pro, -2 * 24); // ended two days ago (the lifecycle job has not run yet)
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.source").value("LAUNCH_OFFER"))
        .andExpect(jsonPath("$.lastPaid.planCode").value("BROKER_PRO"))
        .andExpect(jsonPath("$.lastPaid.endedAt").exists());
    jobs.runLifecycle();
    assertThat(sub(pro, "status")).isEqualTo("EXPIRED");
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.lastPaid.planCode").value("BROKER_PRO"));

    // a new paid plan running hides it
    JsonNode again = checkout(broker, "{\"planCode\":\"BROKER_BUSINESS\",\"billingMonths\":1}");
    confirm(broker, again, "pay_lp2" + again.get("paymentId").asString())
        .andExpect(jsonPath("$.paymentStatus").value("PAID"))
        .andExpect(jsonPath("$.subscription.lastPaid").doesNotExist());
    leftHours(again, -31 * 24); // both ended more than 30 days ago
    jdbc.update(
        "update subscriptions s join payments p on p.subscription_id = s.id"
            + " set s.ends_at = now(6) - interval 40 day, s.starts_at = now(6) - interval 70 day"
            + " where p.public_id = ?",
        pro.get("paymentId").asString());
    call(get("/api/v1/me/subscription"), broker)
        .andExpect(jsonPath("$.source").value("LAUNCH_OFFER"))
        .andExpect(jsonPath("$.lastPaid").doesNotExist());
  }
}
