package com.propertyhub.subscription.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Gateway for {@code local} and {@code test}: no network, deterministic order ids ({@code
 * order_fake_<receipt>}), real HMAC checks with the configured secrets (or the dev-only fallbacks
 * below when unset), so the whole flow runs without Razorpay keys.
 */
@Component
@Profile("local | test")
class FakePaymentGateway implements PaymentGatewayPort {

  private static final Logger log = LoggerFactory.getLogger(FakePaymentGateway.class);

  /** Dev-only fallbacks, never used outside local/test. */
  static final String DEV_KEY_ID = "rzp_test_fake";

  static final String DEV_KEY_SECRET = "fake-gateway-key-secret";
  static final String DEV_WEBHOOK_SECRET = "fake-gateway-webhook-secret";

  private final String keyId;
  private final String keySecret;
  private final String webhookSecret;

  FakePaymentGateway(PaymentProperties props) {
    PaymentProperties.Razorpay r = props.razorpay();
    this.keyId = StringUtils.hasText(r.keyId()) ? r.keyId() : DEV_KEY_ID;
    this.keySecret = StringUtils.hasText(r.keySecret()) ? r.keySecret() : DEV_KEY_SECRET;
    this.webhookSecret =
        StringUtils.hasText(r.webhookSecret()) ? r.webhookSecret() : DEV_WEBHOOK_SECRET;
  }

  @Override
  public String keyId() {
    return keyId;
  }

  @Override
  public String createOrder(long amountPaise, String currency, String receipt) {
    String orderId = "order_fake_" + receipt;
    log.info(
        "event=payment_order_created gateway=fake orderId={} amountPaise={}", orderId, amountPaise);
    return orderId;
  }

  @Override
  public boolean isValidPaymentSignature(String orderId, String paymentId, String signature) {
    return RazorpaySignatures.paymentMatches(keySecret, orderId, paymentId, signature);
  }

  @Override
  public boolean isValidWebhookSignature(byte[] body, String signature) {
    return RazorpaySignatures.matches(webhookSecret, body, signature);
  }
}
