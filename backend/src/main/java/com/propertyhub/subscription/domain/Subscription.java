package com.propertyhub.subscription.domain;

import com.propertyhub.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One purchase of a PLAN or ADD_ON (REQ-005 r7, r8). The period is set at activation; until then
 * the purchase is PENDING_PAYMENT. {@code userId} and {@code propertyId} are other modules' ids.
 */
@Entity
@Table(name = "subscriptions")
public class Subscription extends BaseEntity {

  @Column(name = "user_id", nullable = false, updatable = false)
  private Long userId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "plan_id", nullable = false, updatable = false)
  private Plan plan;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "plan_snapshot", nullable = false)
  private Map<String, Object> planSnapshot;

  @JdbcTypeCode(SqlTypes.TINYINT)
  @Column(name = "billing_months", updatable = false)
  private Integer billingMonths;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 32)
  private SubscriptionStatus status;

  @Column(name = "starts_at")
  private Instant startsAt;

  @Column(name = "ends_at")
  private Instant endsAt;

  @Column(name = "property_id", updatable = false)
  private Long propertyId;

  @Column(name = "reminder_sent_at")
  private Instant reminderSentAt;

  protected Subscription() {}

  public static Subscription pending(
      long userId, Plan plan, PlanSnapshot snapshot, Integer billingMonths, Long propertyId) {
    Subscription s = new Subscription();
    s.userId = userId;
    s.plan = Objects.requireNonNull(plan);
    s.planSnapshot = snapshot.toMap();
    s.billingMonths = billingMonths;
    s.propertyId = propertyId;
    s.status = SubscriptionStatus.PENDING_PAYMENT;
    return s;
  }

  /**
   * Switches the purchase on for {@code [startsAt, endsAt)}: ACTIVE if it has begun, else
   * SCHEDULED.
   */
  public void activate(Instant startsAt, Instant endsAt, Instant now) {
    if (!endsAt.isAfter(startsAt)) {
      throw new IllegalArgumentException("period must not be empty");
    }
    this.startsAt = startsAt;
    this.endsAt = endsAt;
    this.status = startsAt.isAfter(now) ? SubscriptionStatus.SCHEDULED : SubscriptionStatus.ACTIVE;
  }

  /**
   * Paid for but never switched on: pending, or a pending checkout that expired or was replaced.
   */
  public boolean awaitsActivation() {
    return startsAt == null
        && (status == SubscriptionStatus.PENDING_PAYMENT || status == SubscriptionStatus.CANCELLED);
  }

  /** An unpaid checkout that expired or was replaced by a newer one. */
  public void cancelPending() {
    if (status == SubscriptionStatus.PENDING_PAYMENT) {
      status = SubscriptionStatus.CANCELLED;
    }
  }

  /**
   * Upgrade credit beyond the price becomes extra days (REQ-005 r8, decision C): the snapshot's
   * period and value grow, so a later upgrade credits them pro rata too.
   */
  public void addBonus(int days, long valuePaise) {
    PlanSnapshot s = snapshot();
    this.planSnapshot =
        new PlanSnapshot(
                s.code(),
                s.audience(),
                s.kind(),
                s.name(),
                s.pricePaise(),
                s.durationDays(),
                s.quarterlyDiscountPct(),
                s.yearlyDiscountPct(),
                s.maxActiveListings(),
                s.maxOperatingCities(),
                s.maxOpenLeads(),
                s.crmEnabled(),
                s.smsReminders(),
                s.dailySummarySms(),
                s.featuredPerMonth(),
                s.priorityReview(),
                s.totalPaise() + valuePaise,
                s.periodDays() + days)
            .toMap();
  }

  /** Moves a not-yet-started purchase to begin at {@code start}, keeping its length. */
  public void reschedule(Instant start, Instant now) {
    Instant end = start.plus(java.time.Duration.between(startsAt, endsAt));
    activate(start, end, now);
    this.reminderSentAt = null;
  }

  /** An upgrade replaces this running plan now: it ends now (EXPIRED) or never ran (CANCELLED). */
  public void supersede(Instant now) {
    if (startsAt != null && startsAt.isBefore(now)) {
      this.endsAt = now;
      this.status = SubscriptionStatus.EXPIRED;
    } else {
      this.status = SubscriptionStatus.CANCELLED;
    }
  }

  public boolean coversInstant(Instant now) {
    return (status == SubscriptionStatus.ACTIVE || status == SubscriptionStatus.SCHEDULED)
        && startsAt != null
        && !startsAt.isAfter(now)
        && endsAt.isAfter(now);
  }

  public PlanSnapshot snapshot() {
    return PlanSnapshot.fromMap(planSnapshot);
  }

  public Long getUserId() {
    return userId;
  }

  public Plan getPlan() {
    return plan;
  }

  public Integer getBillingMonths() {
    return billingMonths;
  }

  public SubscriptionStatus getStatus() {
    return status;
  }

  public Instant getStartsAt() {
    return startsAt;
  }

  public Instant getEndsAt() {
    return endsAt;
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public Instant getReminderSentAt() {
    return reminderSentAt;
  }
}
