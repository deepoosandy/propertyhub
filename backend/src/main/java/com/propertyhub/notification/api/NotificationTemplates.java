package com.propertyhub.notification.api;

/**
 * Template codes configured under {@code app.notification.templates.<CODE>} (REQ-004). Payload keys
 * fill the {@code {name}} placeholders of the in-app title/body and are sent to MSG91 as flow
 * template variables.
 */
public final class NotificationTemplates {

  /** To the listing poster: a new enquiry arrived. */
  public static final String ENQUIRY_RECEIVED = "ENQUIRY_RECEIVED";

  /** To the buyer: their enquiry was sent. */
  public static final String ENQUIRY_CONFIRMATION = "ENQUIRY_CONFIRMATION";

  /** To the broker: a follow-up became due (enqueue with {@code scheduledAt} = due time). */
  public static final String FOLLOW_UP_DUE = "FOLLOW_UP_DUE";

  /**
   * To the broker: 08:00 IST summary of today's follow-ups and site visits. The scheduled job that
   * enqueues it lives in crm (it owns follow-ups).
   */
  public static final String DAILY_SUMMARY = "DAILY_SUMMARY";

  /**
   * To a user with a paid plan: it ends in 3 days and nothing follows it (REQ-005 r7). Enqueued by
   * subscription's renewal reminder job.
   */
  public static final String PLAN_RENEWAL_DUE = "PLAN_RENEWAL_DUE";

  /**
   * To a user whose captured payment could not be applied (the upgrade credit it relied on was
   * gone, REQ-005 r8): the admin refunds it. In-app only.
   */
  public static final String PAYMENT_REFUND_DUE = "PAYMENT_REFUND_DUE";

  private NotificationTemplates() {}
}
