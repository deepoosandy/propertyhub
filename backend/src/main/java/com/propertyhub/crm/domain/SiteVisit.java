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

/**
 * A planned property visit with a lead. {@code propertyId} references a listing by internal id
 * (null = off-platform property); {@code ownerUserId} is copied from the lead.
 */
@Entity
@Table(name = "site_visits")
public class SiteVisit extends BaseEntity {

  @Column(name = "lead_id", nullable = false, updatable = false)
  private Long leadId;

  @Column(name = "owner_user_id", nullable = false, updatable = false)
  private Long ownerUserId;

  @Column(name = "property_id", updatable = false)
  private Long propertyId;

  @Column(name = "scheduled_at", nullable = false)
  private Instant scheduledAt;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "status", nullable = false, length = 32)
  private SiteVisitStatus status;

  @Column(name = "note", length = 500)
  private String note;

  @Column(name = "outcome_note", length = 1000)
  private String outcomeNote;

  @JdbcTypeCode(SqlTypes.TINYINT)
  @Column(name = "feedback_rating")
  private Integer feedbackRating;

  protected SiteVisit() {}

  public SiteVisit(
      Long leadId, Long ownerUserId, Long propertyId, Instant scheduledAt, String note) {
    this.leadId = leadId;
    this.ownerUserId = ownerUserId;
    this.propertyId = propertyId;
    this.scheduledAt = scheduledAt;
    this.note = note;
    this.status = SiteVisitStatus.SCHEDULED;
  }

  public boolean isOpen() {
    return status == SiteVisitStatus.SCHEDULED;
  }

  /** COMPLETED (rating 1-5 allowed), CANCELLED or NO_SHOW. */
  public void close(SiteVisitStatus to, String outcomeNote, Integer feedbackRating) {
    if (to == SiteVisitStatus.SCHEDULED) {
      throw new IllegalArgumentException("close needs a final status");
    }
    if (feedbackRating != null && to != SiteVisitStatus.COMPLETED) {
      throw new IllegalArgumentException("rating only for COMPLETED");
    }
    status = to;
    this.outcomeNote = outcomeNote;
    this.feedbackRating = feedbackRating;
  }

  public void reschedule(Instant scheduledAt) {
    this.scheduledAt = scheduledAt;
  }

  public Long getLeadId() {
    return leadId;
  }

  public Long getOwnerUserId() {
    return ownerUserId;
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public Instant getScheduledAt() {
    return scheduledAt;
  }

  public SiteVisitStatus getStatus() {
    return status;
  }

  public String getNote() {
    return note;
  }

  public String getOutcomeNote() {
    return outcomeNote;
  }

  public Integer getFeedbackRating() {
    return feedbackRating;
  }
}
