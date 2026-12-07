package com.propertyhub.subscription.application;

/**
 * The payment gateway (ADR-011: Razorpay). Adapters: {@link RazorpayGateway} (REST API) outside
 * {@code local}/{@code test}, {@link FakePaymentGateway} in them.
 */
public interface PaymentGatewayPort {

  /** Public key id for the client Checkout SDK. */
  String keyId();

  /**
   * Creates an order and returns its id.
   *
   * @param receipt our payment public id (shown in the Razorpay dashboard)
   * @throws com.propertyhub.subscription.domain.PaymentGatewayException when it fails
   */
  String createOrder(long amountPaise, String currency, String receipt);

  /** Checkout result: signature = HMAC-SHA256(orderId + "|" + paymentId, key secret). */
  boolean isValidPaymentSignature(String orderId, String paymentId, String signature);

  /** Webhook: signature = HMAC-SHA256(raw body, webhook secret). */
  boolean isValidWebhookSignature(byte[] body, String signature);
}
