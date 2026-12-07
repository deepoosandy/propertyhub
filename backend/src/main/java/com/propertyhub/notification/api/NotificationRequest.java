package com.propertyhub.notification.api;

import com.propertyhub.shared.util.PhoneMasking;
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
 * @param target what the notification is about (IN_APP: the item's link); optional. {@link
 *     NotificationApi#cancelUpcoming} withdraws undelivered rows of any channel by it
 */
public record NotificationRequest(
    Long userId,
    NotificationChannel channel,
    String templateCode,
    String recipient,
    Map<String, String> payload,
    Instant scheduledAt,
    NotificationTarget target) {

  public NotificationRequest {
    Objects.requireNonNull(channel, "channel");
    Objects.requireNonNull(templateCode, "templateCode");
    payload = payload == null ? Map.of() : Map.copyOf(payload);
  }

  /** Masked phone and payload keys only: safe to log. */
  @Override
  public String toString() {
    return "NotificationRequest[userId="
        + userId
        + ", channel="
        + channel
        + ", templateCode="
        + templateCode
        + ", recipient="
        + (recipient == null ? null : PhoneMasking.mask(recipient))
        + ", payloadKeys="
        + payload.keySet()
        + ", scheduledAt="
        + scheduledAt
        + ", target="
        + target
        + "]";
  }

  public static NotificationRequest inApp(
      long userId, String templateCode, Map<String, String> payload, Instant scheduledAt) {
    return inApp(userId, templateCode, payload, scheduledAt, null);
  }

  public static NotificationRequest inApp(
      long userId,
      String templateCode,
      Map<String, String> payload,
      Instant scheduledAt,
      NotificationTarget target) {
    return new NotificationRequest(
        userId, NotificationChannel.IN_APP, templateCode, null, payload, scheduledAt, target);
  }

  public static NotificationRequest sms(
      Long userId, String phone, String templateCode, Map<String, String> payload) {
    return new NotificationRequest(
        userId, NotificationChannel.SMS, templateCode, phone, payload, null, null);
  }

  /** An SMS sent at or after {@code scheduledAt}, withdrawable by {@code target}. */
  public static NotificationRequest sms(
      Long userId,
      String phone,
      String templateCode,
      Map<String, String> payload,
      Instant scheduledAt,
      NotificationTarget target) {
    return new NotificationRequest(
        userId, NotificationChannel.SMS, templateCode, phone, payload, scheduledAt, target);
  }
}
