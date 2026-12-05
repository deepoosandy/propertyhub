package com.propertyhub.notification.api;

/**
 * Transactional outbox for notifications (REQ-004). Must be called inside an existing transaction
 * (propagation MANDATORY; no transaction → {@code IllegalTransactionStateException}): the row is
 * written in that transaction (rolled back with it) and delivered after commit by the dispatcher,
 * at or after {@code scheduledAt}. A {@code @TransactionalEventListener(AFTER_COMMIT)} has no
 * active transaction any more, so it must run with {@code @Transactional(propagation =
 * REQUIRES_NEW)}.
 */
public interface NotificationApi {

  /**
   * Stores the notification and returns its public id.
   *
   * @throws IllegalArgumentException unknown template, unsupported channel (EMAIL, PUSH, WHATSAPP
   *     come later), IN_APP without user or SMS without recipient
   */
  String enqueue(NotificationRequest request);

  /**
   * Withdraws the notifications for {@code target} that nobody has seen yet: IN_APP items not yet
   * visible (scheduled in the future) and undelivered (PENDING) rows. Items already shown stay.
   * Same transaction rules as {@link #enqueue}. Returns the number of rows removed.
   */
  int cancelUpcoming(NotificationTarget target);
}
