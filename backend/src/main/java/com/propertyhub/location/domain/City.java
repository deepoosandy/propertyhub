package com.propertyhub.location.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Reference data seeded by migration; only the active flag is changed (by admins). */
@Entity
@Table(name = "cities")
public class City {

  @Id private Long id;

  @Column(name = "public_id", nullable = false, columnDefinition = "char(26)")
  private String publicId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "state_id", nullable = false)
  private State state;

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "slug", nullable = false)
  private String slug;

  @Column(name = "is_active", nullable = false)
  private boolean active;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  /** Local land-unit sizes; null when not configured for this city. */
  @Column(name = "bigha_in_sqft", precision = 12, scale = 2)
  private BigDecimal bighaInSqft;

  @Column(name = "biswa_in_sqft", precision = 12, scale = 2)
  private BigDecimal biswaInSqft;

  /** Days an approved listing stays live (REQ-002 rule 5); null = no expiry. */
  @Column(name = "listing_expiry_days")
  private Integer listingExpiryDays;

  protected City() {}

  public Long getId() {
    return id;
  }

  public String getPublicId() {
    return publicId;
  }

  public State getState() {
    return state;
  }

  public String getName() {
    return name;
  }

  public String getSlug() {
    return slug;
  }

  public boolean isActive() {
    return active;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public BigDecimal getBighaInSqft() {
    return bighaInSqft;
  }

  public BigDecimal getBiswaInSqft() {
    return biswaInSqft;
  }

  public Integer getListingExpiryDays() {
    return listingExpiryDays;
  }

  public void activate() {
    this.active = true;
  }

  public void deactivate() {
    this.active = false;
  }
}
