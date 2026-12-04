package com.propertyhub.notification.api;

/**
 * Transactional outbox for notifications (REQ-004). Call it inside your own transaction: the row is
 * written in that transaction (rolled back with it) and delivered after commit by the dispatcher,
 * at or after {@code scheduledAt}. Callers that react to domain events should enqueue from their
 * {@code @TransactionalEventListener} in a new transaction, or directly in the use-case
 * transaction.
 */
public interface NotificationApi {

  /**
   * Stores the notification and returns its public id.
   *
   * @throws IllegalArgumentException unknown template, unsupported channel (EMAIL, PUSH, WHATSAPP
   *     come later), IN_APP without user or SMS without recipient
   */
  String enqueue(NotificationRequest request);
}
