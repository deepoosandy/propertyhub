package com.propertyhub.notification.domain;

import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;

/** Outbox row: one notification on one channel. {@code userId} references users.id (no FK). */
@Entity
@Table(name = "notifications")
public class Notification extends BaseEntity {

  public static final int LAST_ERROR_MAX = 500;

  @Column(name = "user_id")
  private Long userId;

  @Enumerated(EnumType.STRING)
  @Column(name = "channel", nullable = false, length = 32)
  private NotificationChannel channel;

  @Column(name = "template_code", nullable = false, length = 64)
  private String templateCode;

  @Column(name = "recipient", length = 255)
  private String recipient;

  @Convert(converter = PayloadConverter.class)
  @Column(name = "payload", columnDefinition = "json")
  private Map<String, String> payload;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 32)
  private NotificationStatus status;

  @Column(name = "attempts", nullable = false)
  private int attempts;

  @Column(name = "last_error", length = LAST_ERROR_MAX)
  private String lastError;

  @Column(name = "scheduled_at", nullable = false)
  private Instant scheduledAt;

  @Column(name = "sent_at")
  private Instant sentAt;

  @Column(name = "read_at")
  private Instant readAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "target_type", length = 32)
  private NotificationTarget.Type targetType;

  @Column(name = "target_public_id", length = 26)
  private String targetPublicId;

  protected Notification() {}

  public Notification(
      Long userId,
      NotificationChannel channel,
      String templateCode,
      String recipient,
      Map<String, String> payload,
      Instant scheduledAt,
      NotificationTarget target) {
    this.userId = userId;
    this.channel = channel;
    this.templateCode = templateCode;
    this.recipient = recipient;
    this.payload = Map.copyOf(payload);
    this.status = NotificationStatus.PENDING;
    this.scheduledAt = scheduledAt;
    if (target != null) {
      this.targetType = target.type();
      this.targetPublicId = target.publicId();
    }
  }

  public void markSent(Instant now) {
    status = NotificationStatus.SENT;
    sentAt = now;
    lastError = null;
  }

  /** Counts the attempt; reschedules at {@code retryAt} or, when {@code null}, gives up. */
  public void recordFailure(String error, Instant retryAt) {
    lastError =
        error == null || error.length() <= LAST_ERROR_MAX
            ? error
            : error.substring(0, LAST_ERROR_MAX);
    if (retryAt == null) {
      status = NotificationStatus.FAILED;
    } else {
      scheduledAt = retryAt;
    }
  }

  /**
   * Claims the row for one delivery attempt: hidden from other dispatchers until the lease ends.
   */
  public void claim(Instant leaseUntil) {
    attempts++;
    scheduledAt = leaseUntil;
  }

  /**
   * Gives back a claimed row that was not attempted (e.g. provider unreachable): the attempt is not
   * counted.
   */
  public void release(Instant retryAt) {
    attempts = Math.max(attempts - 1, 0);
    scheduledAt = retryAt;
  }

  public Long getUserId() {
    return userId;
  }

  public NotificationChannel getChannel() {
    return channel;
  }

  public String getTemplateCode() {
    return templateCode;
  }

  public String getRecipient() {
    return recipient;
  }

  public Map<String, String> getPayload() {
    return payload == null ? Map.of() : payload;
  }

  public NotificationStatus getStatus() {
    return status;
  }

  public int getAttempts() {
    return attempts;
  }

  public String getLastError() {
    return lastError;
  }

  public Instant getScheduledAt() {
    return scheduledAt;
  }

  public Instant getSentAt() {
    return sentAt;
  }

  public Instant getReadAt() {
    return readAt;
  }

  /** The link target, or {@code null}. */
  public NotificationTarget getTarget() {
    return targetType == null ? null : new NotificationTarget(targetType, targetPublicId);
  }
}
