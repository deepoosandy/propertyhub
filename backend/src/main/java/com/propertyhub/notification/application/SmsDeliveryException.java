package com.propertyhub.notification.application;

/**
 * SMS delivery failed. The message is stored in {@code notifications.last_error}, so it must never
 * contain phone numbers, payload values or credentials.
 */
public class SmsDeliveryException extends RuntimeException {

  /** Provider not reachable (connection/timeout): the dispatcher stops its run. */
  public static final String UNREACHABLE = "MSG91_UNREACHABLE";

  private final boolean permanent;

  public SmsDeliveryException(String safeMessage, boolean permanent) {
    super(safeMessage);
    this.permanent = permanent;
  }

  /** Retrying cannot help (e.g. template not configured, request rejected as invalid). */
  public boolean isPermanent() {
    return permanent;
  }
}
