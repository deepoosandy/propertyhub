package com.propertyhub.notification.api;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * One notification to deliver.
 *
 * @param userId internal user id; required for IN_APP, optional otherwise (e.g. a guest buyer)
 * @param recipient E.164 phone for SMS; ignored for IN_APP
 * @param payload template variables (no secrets); never logged
 * @param scheduledAt earliest delivery time; {@code null} means now
 */
public record NotificationRequest(
    Long userId,
    NotificationChannel channel,
    String templateCode,
    String recipient,
    Map<String, String> payload,
    Instant scheduledAt) {

  public NotificationRequest {
    Objects.requireNonNull(channel, "channel");
    Objects.requireNonNull(templateCode, "templateCode");
    payload = payload == null ? Map.of() : Map.copyOf(payload);
  }

  public static NotificationRequest inApp(
      long userId, String templateCode, Map<String, String> payload, Instant scheduledAt) {
    return new NotificationRequest(
        userId, NotificationChannel.IN_APP, templateCode, null, payload, scheduledAt);
  }

  public static NotificationRequest sms(
      Long userId, String phone, String templateCode, Map<String, String> payload) {
    return new NotificationRequest(
        userId, NotificationChannel.SMS, templateCode, phone, payload, null);
  }
}
