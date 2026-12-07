package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RazorpaySignaturesTest {

  private static final String SECRET = "test-only-secret";
  private static final byte[] BODY =
      "{\"event\":\"payment.captured\",\"payload\":{}}".getBytes(StandardCharsets.UTF_8);

  @Test
  void webhookSignatureIsHmacSha256OfTheRawBody() {
    String sig = RazorpaySignatures.hmacHex(SECRET, BODY);
    assertThat(sig).hasSize(64).matches("[0-9a-f]+");
    assertThat(RazorpaySignatures.matches(SECRET, BODY, sig)).isTrue();
    assertThat(RazorpaySignatures.matches(SECRET, BODY, sig.toUpperCase())).isTrue();
  }

  @Test
  void tamperedBodyWrongSecretOrMissingSignatureFail() {
    String sig = RazorpaySignatures.hmacHex(SECRET, BODY);
    byte[] tampered =
        "{\"event\":\"payment.captured\",\"payload\":{} }".getBytes(StandardCharsets.UTF_8);
    assertThat(RazorpaySignatures.matches(SECRET, tampered, sig)).isFalse();
    assertThat(RazorpaySignatures.matches("other-secret", BODY, sig)).isFalse();
    assertThat(RazorpaySignatures.matches(SECRET, BODY, null)).isFalse();
    assertThat(RazorpaySignatures.matches(SECRET, BODY, "")).isFalse();
    assertThat(RazorpaySignatures.matches("", BODY, sig)).isFalse();
    assertThat(RazorpaySignatures.matches(SECRET, BODY, sig.substring(1))).isFalse();
  }

  @Test
  void checkoutSignatureCoversOrderAndPaymentIds() {
    String sig =
        RazorpaySignatures.hmacHex(SECRET, "order_1|pay_1".getBytes(StandardCharsets.UTF_8));
    assertThat(RazorpaySignatures.paymentMatches(SECRET, "order_1", "pay_1", sig)).isTrue();
    assertThat(RazorpaySignatures.paymentMatches(SECRET, "order_1", "pay_2", sig)).isFalse();
    assertThat(RazorpaySignatures.paymentMatches(SECRET, "order_2", "pay_1", sig)).isFalse();
    assertThat(RazorpaySignatures.paymentMatches(SECRET, null, "pay_1", sig)).isFalse();
  }
}
