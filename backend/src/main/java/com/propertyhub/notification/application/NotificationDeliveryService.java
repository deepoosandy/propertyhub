package com.propertyhub.notification.application;

import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.application.NotificationProperties.Dispatcher;
import com.propertyhub.notification.application.NotificationProperties.Template;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.notification.domain.NotificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Short transactions around SMS delivery (claim-then-send). {@link #claimDue} locks due PENDING
 * rows with {@code FOR UPDATE SKIP LOCKED}, counts the attempt and pushes {@code scheduled_at}
 * forward by the lease, then commits; the dispatcher sends outside any transaction and records the
 * outcome per row ({@link #recordSent}, {@link #recordFailure}, {@link #release}), guarded by the
 * version seen at claim time. A crash between claim and record makes the row due again after the
 * lease: delivery is at-least-once.
 */
@Service
public class NotificationDeliveryService {

  private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryService.class);

  private final NotificationRepository notifications;
  private final NotificationTemplateCatalog templates;
  private final Dispatcher settings;

  public NotificationDeliveryService(
      NotificationRepository notifications,
      NotificationTemplateCatalog templates,
      NotificationProperties props) {
    this.notifications = notifications;
    this.templates = templates;
    this.settings = props.dispatcher();
  }

  /** An SMS row claimed until {@code leaseUntil}; {@code version} as committed by the claim. */
  public record SmsClaim(
      Long id,
      int version,
      String publicId,
      String phone,
      String templateId,
      Map<String, String> payload,
      Instant leaseUntil) {

    @Override
    public String toString() {
      return "SmsClaim[id=" + publicId + ", version=" + version + "]";
    }
  }

  /** {@code size} rows were claimed; IN_APP and undeliverable ones are already settled. */
  public record Batch(int size, List<SmsClaim> sms) {}

  @Transactional
  public Batch claimDue(Instant now) {
    List<Notification> due = notifications.lockDue(now, settings.batchSize());
    Instant leaseUntil = now.plus(settings.lease());
    List<Notification> toSend = new ArrayList<>();
    for (Notification n : due) {
      if (n.getChannel() == NotificationChannel.IN_APP) {
        // Not expected (IN_APP rows are stored SENT); settle without moving scheduled_at.
        n.markSent(now);
        continue;
      }
      n.claim(leaseUntil);
      switch (n.getChannel()) {
        case SMS -> {
          if (templates.find(n.getTemplateCode()).isPresent()) {
            toSend.add(n);
          } else {
            fail(n, "TEMPLATE_NOT_CONFIGURED", true, now);
          }
        }
        case EMAIL, PUSH, WHATSAPP -> fail(n, "CHANNEL_NOT_SUPPORTED", true, now);
      }
    }
    notifications.flush(); // versions below are the committed ones
    List<SmsClaim> claims =
        toSend.stream()
            .map(n ->
                new SmsClaim(
                    n.getId(),
                    n.getVersion(),
                    n.getPublicId(),
                    n.getRecipient(),
                    templates.find(n.getTemplateCode()).map(Template::msg91TemplateId).orElse(""),
                    n.getPayload(),
                    leaseUntil))
            .toList();
    return new Batch(due.size(), claims);
  }

  @Transactional
  public void recordSent(SmsClaim claim, Instant now) {
    current(claim).ifPresent(n -> n.markSent(now));
  }

  @Transactional
  public void recordFailure(SmsClaim claim, String error, boolean permanent, Instant now) {
    current(claim).ifPresent(n -> fail(n, error, permanent, now));
  }

  /** The claim was not attempted (e.g. provider unreachable): retry later, attempt not counted. */
  @Transactional
  public void release(SmsClaim claim, Instant now) {
    current(claim).ifPresent(n -> n.release(now.plus(settings.initialBackoff())));
  }

  /** The claimed row, unless the lease ran out and another dispatcher claimed it since. */
  private Optional<Notification> current(SmsClaim claim) {
    Optional<Notification> row =
        notifications
            .findById(claim.id())
            .filter(n ->
                n.getVersion() == claim.version() && n.getStatus() == NotificationStatus.PENDING);
    if (row.isEmpty()) {
      log.warn("event=notification_lease_lost id={}", claim.publicId());
    }
    return row;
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
