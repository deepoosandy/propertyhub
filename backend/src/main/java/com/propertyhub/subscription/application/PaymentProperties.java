package com.propertyhub.subscription.application;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Payments and purchase jobs ({@code app.payment}, ADR-011). Razorpay keys come only from the
 * environment ({@code RAZORPAY_KEY_ID}, {@code RAZORPAY_KEY_SECRET}, {@code
 * RAZORPAY_WEBHOOK_SECRET}) and are never logged. {@code timeZone}: calendar month of the broker
 * featured allowance and the date in the renewal reminder. {@code renewalReminderBefore}: how long
 * before a paid plan ends the reminder goes out (REQ-005 r7: 3 days).
 */
@ConfigurationProperties("app.payment")
public record PaymentProperties(
    Razorpay razorpay, String timeZone, Duration renewalReminderBefore, int jobBatchSize) {

  public PaymentProperties {
    razorpay = razorpay == null ? new Razorpay(null, null, null, null, null, null) : razorpay;
    timeZone = timeZone == null || timeZone.isBlank() ? "Asia/Kolkata" : timeZone.strip();
    ZoneId.of(timeZone);
    renewalReminderBefore =
        renewalReminderBefore == null ? Duration.ofDays(3) : renewalReminderBefore;
    jobBatchSize = jobBatchSize <= 0 ? 200 : jobBatchSize;
  }

  public ZoneId zone() {
    return ZoneId.of(timeZone);
  }

  public record Razorpay(
      String keyId,
      String keySecret,
      String webhookSecret,
      String baseUrl,
      Duration connectTimeout,
      Duration readTimeout) {

    public Razorpay {
      baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://api.razorpay.com" : baseUrl;
      connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
      readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
    }

    /** Secrets masked. */
    @Override
    public String toString() {
      return "Razorpay[keyId="
          + keyId
          + ", keySecret="
          + mask(keySecret)
          + ", webhookSecret="
          + mask(webhookSecret)
          + ", baseUrl="
          + baseUrl
          + "]";
    }

    private static String mask(String secret) {
      return secret == null || secret.isEmpty() ? "<unset>" : "***";
    }
  }
}
