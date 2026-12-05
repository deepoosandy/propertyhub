package com.propertyhub.notification.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.notification.application.NotificationTemplateCatalog.Rendered;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationErrors;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.UnauthorizedException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Outbox writes (NotificationApi) and the caller's in-app inbox. */
@Service
public class NotificationService implements NotificationApi {

  private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
  private static final Pattern E164 = Pattern.compile("^\\+[1-9]\\d{6,14}$");
  private static final int READ_ALL_CHUNK = 500;

  private final NotificationRepository notifications;
  private final NotificationTemplateCatalog templates;
  private final IdentityApi identity;
  private final int smsVariableMaxLength;
  private final Clock clock;

  public NotificationService(
      NotificationRepository notifications,
      NotificationTemplateCatalog templates,
      NotificationProperties props,
      IdentityApi identity,
      Clock clock) {
    this.notifications = notifications;
    this.templates = templates;
    this.identity = identity;
    this.smsVariableMaxLength = props.smsVariableMaxLength();
    this.clock = clock;
  }

  /**
   * Requires the caller's transaction (MANDATORY), so a rollback there discards the notification
   * too. AFTER_COMMIT listeners must open their own ({@code REQUIRES_NEW}) transaction.
   */
  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public String enqueue(NotificationRequest request) {
    if (templates.find(request.templateCode()).isEmpty()) {
      throw new IllegalArgumentException("Unknown notification template " + request.templateCode());
    }
    String recipient =
        switch (request.channel()) {
          case SMS -> {
            if (request.recipient() == null || !E164.matcher(request.recipient()).matches()) {
              throw new IllegalArgumentException("SMS needs an E.164 recipient phone");
            }
            yield request.recipient();
          }
          case IN_APP -> {
            if (request.userId() == null) {
              throw new IllegalArgumentException("IN_APP needs a userId");
            }
            yield null;
          }
          case EMAIL, PUSH, WHATSAPP ->
              throw new IllegalArgumentException(
                  "Channel " + request.channel() + " is not supported yet");
        };
    Instant now = clock.instant();
    Instant scheduledAt = request.scheduledAt() == null ? now : request.scheduledAt();
    Notification notification =
        new Notification(
            request.userId(),
            request.channel(),
            request.templateCode(),
            recipient,
            request.channel() == NotificationChannel.SMS
                ? capped(request.payload())
                : request.payload(),
            scheduledAt,
            request.channel() == NotificationChannel.IN_APP ? request.target() : null);
    // In-app items need no delivery: stored as SENT and shown once scheduled_at has passed (the
    // dispatcher never touches them, so scheduled_at keeps the intended time).
    if (request.channel() == NotificationChannel.IN_APP) {
      notification.markSent(scheduledAt.isAfter(now) ? scheduledAt : now);
    }
    notifications.save(notification);
    log.info(
        "event=notification_enqueued id={} channel={} template={} status={}",
        notification.getPublicId(),
        notification.getChannel(),
        notification.getTemplateCode(),
        notification.getStatus());
    return notification.getPublicId();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public int cancelUpcoming(NotificationTarget target) {
    int removed = notifications.deleteUpcoming(target.type(), target.publicId(), clock.instant());
    if (removed > 0) {
      log.info(
          "event=notification_cancelled targetType={} target={} count={}",
          target.type(),
          target.publicId(),
          removed);
    }
    return removed;
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationView> inbox(
      CurrentUser caller, boolean unreadOnly, int page, int size) {
    long userId = userId(caller);
    return PageResponse.of(
        notifications.findInbox(userId, unreadOnly, clock.instant(), PageRequest.of(page, size)),
        this::view);
  }

  @Transactional(readOnly = true)
  public long unreadCount(CurrentUser caller) {
    return notifications.countUnread(userId(caller), clock.instant());
  }

  /**
   * Idempotent conditional update by primary key (no entity load, no version check), so it cannot
   * conflict or deadlock with a concurrent read-all. Another user's item is reported as not found.
   */
  @Transactional
  public void markRead(CurrentUser caller, String publicId) {
    long id =
        notifications
            .findInboxItemId(publicId, userId(caller), clock.instant())
            .orElseThrow(() ->
                new NotFoundException(
                    NotificationErrors.NOTIFICATION_NOT_FOUND, "Notification not found"));
    notifications.markRead(List.of(id), clock.instant());
  }

  @Transactional
  public int markAllRead(CurrentUser caller) {
    Instant now = clock.instant();
    List<Long> ids = notifications.findUnreadIds(userId(caller), now);
    int updated = 0;
    for (int from = 0; from < ids.size(); from += READ_ALL_CHUNK) {
      updated +=
          notifications.markRead(
              ids.subList(from, Math.min(from + READ_ALL_CHUNK, ids.size())), now);
    }
    return updated;
  }

  /** SMS template variables cut to the configured length (DLT limit), ending in an ellipsis. */
  private Map<String, String> capped(Map<String, String> payload) {
    Map<String, String> out = new LinkedHashMap<>();
    payload.forEach((k, v) ->
        out.put(
            k,
            v.length() <= smsVariableMaxLength
                ? v
                : v.substring(0, smsVariableMaxLength - 1).stripTrailing() + "…"));
    return out;
  }

  private NotificationView view(Notification n) {
    Rendered text = templates.render(n.getTemplateCode(), n.getPayload());
    return new NotificationView(
        n.getPublicId(),
        n.getTemplateCode(),
        text.title(),
        StringUtils.hasText(text.body()) ? text.body() : null,
        n.getReadAt() != null,
        n.getScheduledAt(),
        n.getReadAt(),
        n.getTarget());
  }

  private long userId(CurrentUser caller) {
    return identity
        .findActiveUserId(caller.publicId())
        .orElseThrow(() -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
  }
}
