package com.propertyhub.notification.application;

import com.propertyhub.notification.application.NotificationProperties.Dispatcher;
import com.propertyhub.notification.application.NotificationProperties.Template;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Delivers one batch of due PENDING notifications. The batch is locked with {@code FOR UPDATE SKIP
 * LOCKED} for the whole transaction, so parallel dispatchers never deliver the same row; delivery
 * is at-least-once (an SMS sent just before a failed commit is sent again).
 */
@Service
public class NotificationDeliveryService {

  private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryService.class);

  private final NotificationRepository notifications;
  private final NotificationTemplateCatalog templates;
  private final SmsSender sms;
  private final Dispatcher settings;

  public NotificationDeliveryService(
      NotificationRepository notifications,
      NotificationTemplateCatalog templates,
      SmsSender sms,
      NotificationProperties props) {
    this.notifications = notifications;
    this.templates = templates;
    this.sms = sms;
    this.settings = props.dispatcher();
  }

  /** Returns the number of rows processed (sent, rescheduled or failed). */
  @Transactional
  public int deliverDue(Instant now) {
    List<Notification> due = notifications.lockDue(now, settings.batchSize());
    for (Notification n : due) {
      deliver(n, now);
    }
    return due.size();
  }

  void deliver(Notification n, Instant now) {
    n.countAttempt();
    switch (n.getChannel()) {
      case IN_APP -> n.markSent(now);
      case SMS -> sendSms(n, now);
      case EMAIL, PUSH, WHATSAPP -> fail(n, "CHANNEL_NOT_SUPPORTED", true, now);
    }
  }

  private void sendSms(Notification n, Instant now) {
    Optional<Template> template = templates.find(n.getTemplateCode());
    if (template.isEmpty()) {
      fail(n, "TEMPLATE_NOT_CONFIGURED", true, now);
      return;
    }
    try {
      sms.send(n.getRecipient(), template.get().msg91TemplateId(), n.getPayload());
      n.markSent(now);
    } catch (SmsDeliveryException e) {
      fail(n, e.getMessage(), e.isPermanent(), now);
    } catch (RuntimeException e) {
      // Exception messages may echo request data: store the type only.
      fail(n, "UNEXPECTED_ERROR " + e.getClass().getSimpleName(), false, now);
    }
  }

  private void fail(Notification n, String error, boolean permanent, Instant now) {
    Instant retryAt =
        permanent || n.getAttempts() >= settings.maxAttempts() ? null : now.plus(backoff(n));
    n.recordFailure(error, retryAt);
    log.warn(
        "event=notification_delivery_failed id={} channel={} attempts={} error={} retryAt={}",
        n.getPublicId(),
        n.getChannel(),
        n.getAttempts(),
        error,
        retryAt);
  }

  /** initialBackoff * 2^(attempts - 1), capped at maxBackoff. */
  Duration backoff(Notification n) {
    int doublings = Math.min(Math.max(n.getAttempts() - 1, 0), 30);
    Duration delay = settings.initialBackoff().multipliedBy(1L << doublings);
    return delay.compareTo(settings.maxBackoff()) > 0 ? settings.maxBackoff() : delay;
  }
}
