package com.propertyhub.crm.domain;

import com.propertyhub.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A planned contact with a lead. {@code ownerUserId} is copied from the lead. */
@Entity
@Table(name = "follow_ups")
public class FollowUp extends BaseEntity {

  @Column(name = "lead_id", nullable = false, updatable = false)
  private Long leadId;

  @Column(name = "owner_user_id", nullable = false, updatable = false)
  private Long ownerUserId;

  @Column(name = "due_at", nullable = false)
  private Instant dueAt;

  @Column(name = "note", length = 1000)
  private String note;

  @Column(name = "outcome_note", length = 1000)
  private String outcomeNote;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "status", nullable = false, length = 32)
  private FollowUpStatus status;

  @Column(name = "completed_at")
  private Instant completedAt;

  protected FollowUp() {}

  public FollowUp(Long leadId, Long ownerUserId, Instant dueAt, String note) {
    this.leadId = leadId;
    this.ownerUserId = ownerUserId;
    this.dueAt = dueAt;
    this.note = note;
    this.status = FollowUpStatus.PENDING;
  }

  public boolean isOpen() {
    return status == FollowUpStatus.PENDING;
  }

  public void complete(String outcomeNote, Instant now) {
    status = FollowUpStatus.DONE;
    this.outcomeNote = outcomeNote;
    completedAt = now;
  }

  public void cancel(Instant now) {
    status = FollowUpStatus.CANCELLED;
    completedAt = now;
  }

  public void reschedule(Instant dueAt) {
    this.dueAt = dueAt;
  }

  public void setNote(String note) {
    this.note = note;
  }

  public Long getLeadId() {
    return leadId;
  }

  public Long getOwnerUserId() {
    return ownerUserId;
  }

  public Instant getDueAt() {
    return dueAt;
  }

  public String getNote() {
    return note;
  }

  public String getOutcomeNote() {
    return outcomeNote;
  }

  public FollowUpStatus getStatus() {
    return status;
  }

  public Instant getCompletedAt() {
    return completedAt;
  }
}
