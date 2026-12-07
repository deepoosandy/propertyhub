package com.propertyhub.subscription.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A plan or add-on (REQ-005). Prices and limits are admin-edited data; {@code null} limit =
 * unlimited. Code, audience, kind and duration are fixed after seeding.
 */
@Entity
@Table(name = "plans")
public class Plan {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "code", nullable = false, updatable = false, length = 40)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(name = "audience", nullable = false, updatable = false, length = 16)
  private PlanAudience audience;

  @Enumerated(EnumType.STRING)
  @Column(name = "kind", nullable = false, updatable = false, length = 16)
  private PlanKind kind;

  @Column(name = "name", nullable = false, length = 60)
  private String name;

  @Column(name = "price_paise", nullable = false)
  private long pricePaise;

  @Column(name = "duration_days", nullable = false, updatable = false)
  private int durationDays;

  @JdbcTypeCode(SqlTypes.TINYINT)
  @Column(name = "quarterly_discount_pct", nullable = false)
  private int quarterlyDiscountPct;

  @JdbcTypeCode(SqlTypes.TINYINT)
  @Column(name = "yearly_discount_pct", nullable = false)
  private int yearlyDiscountPct;

  @Column(name = "max_active_listings")
  private Integer maxActiveListings;

  @Column(name = "max_operating_cities")
  private Integer maxOperatingCities;

  @Column(name = "max_open_leads")
  private Integer maxOpenLeads;

  @Column(name = "crm_enabled", nullable = false)
  private boolean crmEnabled;

  @Column(name = "sms_reminders", nullable = false)
  private boolean smsReminders;

  @Column(name = "daily_summary_sms", nullable = false)
  private boolean dailySummarySms;

  @Column(name = "featured_per_month", nullable = false)
  private int featuredPerMonth;

  @Column(name = "priority_review", nullable = false)
  private boolean priorityReview;

  @Column(name = "is_active", nullable = false)
  private boolean active;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false, insertable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "version", nullable = false)
  private int version;

  protected Plan() {}

  /** Applies an admin edit (validated at the edge). */
  public void edit(PlanTerms terms, Instant now) {
    this.name = terms.name();
    this.pricePaise = terms.pricePaise();
    this.quarterlyDiscountPct = terms.quarterlyDiscountPct();
    this.yearlyDiscountPct = terms.yearlyDiscountPct();
    this.maxActiveListings = terms.maxActiveListings();
    this.maxOperatingCities = terms.maxOperatingCities();
    this.maxOpenLeads = terms.maxOpenLeads();
    this.crmEnabled = terms.crmEnabled();
    this.smsReminders = terms.smsReminders();
    this.dailySummarySms = terms.dailySummarySms();
    this.featuredPerMonth = terms.featuredPerMonth();
    this.priorityReview = terms.priorityReview();
    this.active = terms.active();
    this.updatedAt = now;
  }

  public Long getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public PlanAudience getAudience() {
    return audience;
  }

  public PlanKind getKind() {
    return kind;
  }

  public String getName() {
    return name;
  }

  public long getPricePaise() {
    return pricePaise;
  }

  public int getDurationDays() {
    return durationDays;
  }

  public int getQuarterlyDiscountPct() {
    return quarterlyDiscountPct;
  }

  public int getYearlyDiscountPct() {
    return yearlyDiscountPct;
  }

  public Integer getMaxActiveListings() {
    return maxActiveListings;
  }

  public Integer getMaxOperatingCities() {
    return maxOperatingCities;
  }

  public Integer getMaxOpenLeads() {
    return maxOpenLeads;
  }

  public boolean isCrmEnabled() {
    return crmEnabled;
  }

  public boolean isSmsReminders() {
    return smsReminders;
  }

  public boolean isDailySummarySms() {
    return dailySummarySms;
  }

  public int getFeaturedPerMonth() {
    return featuredPerMonth;
  }

  public boolean isPriorityReview() {
    return priorityReview;
  }

  public boolean isActive() {
    return active;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public int getVersion() {
    return version;
  }
}
