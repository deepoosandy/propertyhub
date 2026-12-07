package com.propertyhub.subscription.application;

import com.propertyhub.subscription.domain.PaymentGatewayException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Razorpay over its REST API (ADR-011): {@code POST /v1/orders} with Basic auth (key id, key
 * secret). Active outside {@code local} and {@code test}; refuses to start without all three keys.
 * Keys, signatures and response bodies are never logged.
 */
@Component
@Profile("!local & !test")
class RazorpayGateway implements PaymentGatewayPort {

  private static final Logger log = LoggerFactory.getLogger(RazorpayGateway.class);

  private final RestClient client;
  private final String keyId;
  private final String keySecret;
  private final String webhookSecret;

  @Autowired
  RazorpayGateway(RestClient.Builder builder, PaymentProperties props) {
    this(
        props,
        builder.requestFactory(
            ClientHttpRequestFactoryBuilder.detect()
                .build(
                    HttpClientSettings.defaults()
                        .withConnectTimeout(props.razorpay().connectTimeout())
                        .withReadTimeout(props.razorpay().readTimeout()))));
  }

  /** For tests: uses the builder's request factory as-is (e.g. a MockRestServiceServer). */
  RazorpayGateway(PaymentProperties props, RestClient.Builder builder) {
    PaymentProperties.Razorpay r = props.razorpay();
    if (!StringUtils.hasText(r.keyId())
        || !StringUtils.hasText(r.keySecret())
        || !StringUtils.hasText(r.webhookSecret())) {
      throw new IllegalStateException(
          "RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET must be set");
    }
    this.keyId = r.keyId();
    this.keySecret = r.keySecret();
    this.webhookSecret = r.webhookSecret();
    String basic =
        Base64.getEncoder()
            .encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));
    this.client =
        builder
            .baseUrl(r.baseUrl())
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + basic)
            .build();
  }

  @Override
  public String keyId() {
    return keyId;
  }

  @Override
  public String createOrder(long amountPaise, String currency, String receipt) {
    OrderResponse response;
    try {
      response =
          client
              .post()
              .uri("/v1/orders")
              .contentType(MediaType.APPLICATION_JSON)
              .body(Map.of("amount", amountPaise, "currency", currency, "receipt", receipt))
              .retrieve()
              .body(OrderResponse.class);
    } catch (RestClientResponseException e) {
      log.warn(
          "event=payment_order_failed gateway=razorpay receipt={} status={}",
          receipt,
          e.getStatusCode().value());
      throw new PaymentGatewayException("The payment gateway refused the order; try again");
    } catch (RestClientException e) {
      log.warn(
          "event=payment_order_failed gateway=razorpay receipt={} error={}",
          receipt,
          e.getClass().getSimpleName());
      throw new PaymentGatewayException("The payment gateway is unreachable; try again");
    }
    if (response == null || !StringUtils.hasText(response.id())) {
      log.warn("event=payment_order_failed gateway=razorpay receipt={} error=no_id", receipt);
      throw new PaymentGatewayException("The payment gateway gave no order; try again");
    }
    log.info(
        "event=payment_order_created gateway=razorpay orderId={} receipt={} amountPaise={}",
        response.id(),
        receipt,
        amountPaise);
    return response.id();
  }

  @Override
  public boolean isValidPaymentSignature(String orderId, String paymentId, String signature) {
    return RazorpaySignatures.paymentMatches(keySecret, orderId, paymentId, signature);
  }

  @Override
  public boolean isValidWebhookSignature(byte[] body, String signature) {
    return RazorpaySignatures.matches(webhookSecret, body, signature);
  }

  record OrderResponse(String id, Long amount, String currency, String status) {}
}
