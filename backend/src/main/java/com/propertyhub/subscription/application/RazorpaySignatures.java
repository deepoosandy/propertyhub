package com.propertyhub.subscription.application;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Razorpay's HMAC-SHA256 signatures (lower-case hex), compared in constant time. */
final class RazorpaySignatures {

  private RazorpaySignatures() {}

  static String hmacHex(String secret, byte[] data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(data));
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HmacSHA256 unavailable", e);
    }
  }

  static boolean matches(String secret, byte[] data, String signature) {
    if (secret == null || secret.isEmpty() || signature == null || signature.isEmpty()) {
      return false;
    }
    byte[] expected = hmacHex(secret, data).getBytes(StandardCharsets.US_ASCII);
    byte[] given =
        signature.strip().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
    return MessageDigest.isEqual(expected, given);
  }

  static boolean paymentMatches(String keySecret, String orderId, String paymentId, String sig) {
    if (orderId == null || paymentId == null) {
      return false;
    }
    return matches(keySecret, (orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8), sig);
  }
}
