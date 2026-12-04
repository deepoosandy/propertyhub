package com.propertyhub.moderation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Append-only audit row of one moderator decision. {@code targetId} and {@code moderatorUserId} are
 * other modules' internal ids (no FKs, no JPA relations).
 */
@Entity
@Table(name = "moderation_actions")
public class ModerationAction {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "target_type", nullable = false, length = 32, updatable = false)
  private TargetType targetType;

  @Column(name = "target_id", nullable = false, updatable = false)
  private Long targetId;

  @Column(name = "moderator_user_id", nullable = false, updatable = false)
  private Long moderatorUserId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "action", nullable = false, length = 32, updatable = false)
  private ModerationActionType action;

  @Column(name = "reason_code", length = 50, updatable = false)
  private String reasonCode;

  @Column(name = "note", length = 1000, updatable = false)
  private String note;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected ModerationAction() {}

  public static ModerationAction record(
      TargetType targetType,
      Long targetId,
      Long moderatorUserId,
      ModerationActionType action,
      String reasonCode,
      String note,
      Instant now) {
    ModerationAction a = new ModerationAction();
    a.targetType = targetType;
    a.targetId = targetId;
    a.moderatorUserId = moderatorUserId;
    a.action = action;
    a.reasonCode = reasonCode;
    a.note = note;
    a.createdAt = now;
    return a;
  }

  public Long getId() {
    return id;
  }

  public TargetType getTargetType() {
    return targetType;
  }

  public Long getTargetId() {
    return targetId;
  }

  public Long getModeratorUserId() {
    return moderatorUserId;
  }

  public ModerationActionType getAction() {
    return action;
  }

  public String getReasonCode() {
    return reasonCode;
  }

  public String getNote() {
    return note;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
