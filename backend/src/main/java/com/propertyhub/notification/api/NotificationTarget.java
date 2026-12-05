package com.propertyhub.notification.api;

import java.util.Objects;

/**
 * What an in-app notification links to (contract {@code Notification.target}), e.g. the poster's
 * lead for a new enquiry. {@code publicId} is the target's public ULID, never an internal id.
 */
public record NotificationTarget(Type type, String publicId) {

  public static final int PUBLIC_ID_LENGTH = 26;

  public NotificationTarget {
    Objects.requireNonNull(type, "type");
    if (publicId == null || publicId.length() != PUBLIC_ID_LENGTH) {
      throw new IllegalArgumentException("target publicId must be a 26-character ULID");
    }
  }

  /** Contract enum {@code Notification.target.type}. */
  public enum Type {
    ENQUIRY,
    LEAD,
    FOLLOW_UP,
    SITE_VISIT
  }

  public static NotificationTarget enquiry(String publicId) {
    return new NotificationTarget(Type.ENQUIRY, publicId);
  }

  public static NotificationTarget lead(String publicId) {
    return new NotificationTarget(Type.LEAD, publicId);
  }
}
