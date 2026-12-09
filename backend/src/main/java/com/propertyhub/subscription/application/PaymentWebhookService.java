package com.propertyhub.subscription.application;

import com.propertyhub.shared.util.Hashing;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PaymentRepository;
import com.propertyhub.subscription.domain.SubscriptionErrors;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Razorpay webhooks (ADR-011): signature first, then the event is recorded once in {@code
 * payment_webhook_events} and handled in the same transaction (a failure rolls both back, so
 * Razorpay's retry is processed again). payment.captured / order.paid activate the purchase when
 * the amount and currency (INR) match; payment.failed marks an unpaid payment FAILED.
 */
@Service
public class PaymentWebhookService {

  private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);

  static final String RAZORPAY = "razorpay";

  /** Personal data Razorpay may include; dropped before the payload is stored. */
  private static final Set<String> PERSONAL_KEYS =
      Set.of("email", "contact", "vpa", "card", "bank_account", "notes", "customer_details");

  private final PaymentRepository payments;
  private final ActivationService activation;
  private final UserLock userLock;
  private final PaymentGatewayPort gateway;
  private final ObjectMapper json;
  private final TransactionTemplate tx;
  private final Clock clock;

  public PaymentWebhookService(
      PaymentRepository payments,
      ActivationService activation,
      UserLock userLock,
      PaymentGatewayPort gateway,
      ObjectMapper json,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.payments = payments;
    this.activation = activation;
    this.userLock = userLock;
    this.gateway = gateway;
    this.json = json;
    this.tx = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  /**
   * @param eventId {@code X-Razorpay-Event-Id}; when absent the body's SHA-256 stands in
   */
  public void handle(String gatewayName, byte[] body, String signature, String eventId) {
    if (!RAZORPAY.equals(gatewayName)) {
      throw new NotFoundException("NOT_FOUND", "Unknown payment gateway");
    }
    if (body == null || !gateway.isValidWebhookSignature(body, signature)) {
      log.warn("event=payment_webhook_signature_invalid gateway=razorpay");
      throw new BadRequestException(
          SubscriptionErrors.WEBHOOK_SIGNATURE_INVALID, "Webhook signature is not valid");
    }
    JsonNode root;
    try {
      root = json.readTree(body);
    } catch (JacksonException e) {
      throw new BadRequestException("MALFORMED_REQUEST", "Webhook body is not JSON");
    }
    if (root == null || !root.isObject()) {
      throw new BadRequestException("MALFORMED_REQUEST", "Webhook body is not a JSON object");
    }
    String type = truncate(root.path("event").asString(""), 64);
    String id =
        StringUtils.hasText(eventId) && eventId.length() <= 64
            ? eventId.strip()
            : Hashing.sha256Hex(new String(body, StandardCharsets.UTF_8));
    String stored = json.writeValueAsString(redact(root.deepCopy()));
    // The event record rolls back with a lost lock race, so the rerun handles it afresh.
    LockRetry.run(
        "payment_webhook",
        () -> {
          handleOnce(id, type, stored, root);
          return null;
        });
  }

  private void handleOnce(String id, String type, String stored, JsonNode root) {
    tx.executeWithoutResult(s -> {
      Instant now = clock.instant();
      if (payments.recordWebhookEvent(id, type, stored, now) == 0) {
        log.info("event=payment_webhook_duplicate type={} eventId={}", type, id);
        return;
      }
      switch (type) {
        case "payment.captured", "order.paid" -> paid(root, now);
        case "payment.failed" -> failed(root);
        default -> log.info("event=payment_webhook_ignored type={} eventId={}", type, id);
      }
    });
  }

  private void paid(JsonNode root, Instant now) {
    JsonNode entity = root.path("payload").path("payment").path("entity");
    String paymentId = entity.path("id").asString("");
    String orderId = entity.path("order_id").asString("");
    if (orderId.isEmpty()) {
      orderId = root.path("payload").path("order").path("entity").path("id").asString("");
    }
    Optional<Payment> found = lock(orderId);
    if (found.isEmpty() || paymentId.isEmpty()) {
      return;
    }
    Payment payment = found.get();
    long amount = entity.path("amount").asLong(-1);
    String currency = entity.path("currency").asString("");
    if (!payment.getCurrency().equals(currency)) {
      log.warn(
          "event=payment_webhook_currency_mismatch paymentId={} currency={}",
          payment.getPublicId(),
          truncate(currency, 8));
      return;
    }
    if (amount != payment.getAmountPaise()) {
      log.warn(
          "event=payment_webhook_amount_mismatch paymentId={} expectedPaise={} gotPaise={}",
          payment.getPublicId(),
          payment.getAmountPaise(),
          amount);
      return;
    }
    activation.settle(payment, paymentId, now);
  }

  private void failed(JsonNode root) {
    JsonNode entity = root.path("payload").path("payment").path("entity");
    lock(entity.path("order_id").asString(""))
        .ifPresent(p -> {
          p.markFailed(
              truncate(entity.path("id").asString(""), 64),
              truncate(entity.path("error_code").asString("PAYMENT_FAILED"), 255));
          log.info("event=payment_failed paymentId={}", p.getPublicId());
        });
  }

  private Optional<Payment> lock(String orderId) {
    if (orderId.isEmpty()) {
      return Optional.empty();
    }
    // User lock first, then the payment row (same order as checkout and confirm).
    Optional<Long> userId = payments.findUserIdByGatewayOrderId(orderId);
    userId.ifPresent(userLock::lock);
    Optional<Payment> payment =
        userId.isEmpty() ? Optional.empty() : payments.lockByGatewayOrderId(orderId);
    if (payment.isEmpty()) {
      log.warn("event=payment_webhook_unknown_order orderId={}", orderId);
    }
    return payment;
  }

  private static JsonNode redact(JsonNode node) {
    if (node instanceof ObjectNode object) {
      PERSONAL_KEYS.forEach(object::remove);
      object.forEach(PaymentWebhookService::redact);
    } else if (node != null && node.isArray()) {
      node.forEach(PaymentWebhookService::redact);
    }
    return node;
  }

  private static String truncate(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }
}
