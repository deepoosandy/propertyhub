package com.propertyhub.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.domain.Persistable;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** One per user (PK = users.id). {@code rera_state} keeps its DB default and is not mapped yet. */
@Entity
@Table(name = "broker_profiles")
@EntityListeners(AuditingEntityListener.class)
public class BrokerProfile implements Persistable<Long> {

  @Id
  @Column(name = "user_id")
  private Long userId;

  @Column(name = "agency_name", length = 150)
  private String agencyName;

  @Column(name = "rera_number", length = 50)
  private String reraNumber;

  @Column(name = "office_address", length = 300)
  private String officeAddress;

  /** location module city ids; no FK across modules. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "operating_city_ids", nullable = false)
  private List<Long> operatingCityIds = new ArrayList<>();

  @Column(name = "years_experience")
  private Integer yearsExperience;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "verification_status", nullable = false, length = 32)
  private VerificationStatus verificationStatus = VerificationStatus.UNVERIFIED;

  @Column(name = "verified_at")
  private Instant verifiedAt;

  /** When the profile last entered PENDING; the verification queue is ordered by it. */
  @Column(name = "verification_requested_at")
  private Instant verificationRequestedAt;

  @Column(name = "bio", length = 1000)
  private String bio;

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Transient private boolean isNew = true;

  protected BrokerProfile() {}

  public static BrokerProfile create(Long userId) {
    BrokerProfile profile = new BrokerProfile();
    profile.userId = userId;
    return profile;
  }

  /** Full replacement of the broker-editable fields (PUT semantics). */
  public void update(
      String agencyName,
      String reraNumber,
      String officeAddress,
      List<Long> operatingCityIds,
      Integer yearsExperience,
      String bio) {
    this.agencyName = agencyName;
    this.reraNumber = reraNumber;
    this.officeAddress = officeAddress;
    this.operatingCityIds = new ArrayList<>(operatingCityIds);
    this.yearsExperience = yearsExperience;
    this.bio = bio;
  }

  /**
   * Submitting the profile queues it for verification; a verified profile stays verified. Only the
   * transition into PENDING stamps the request time, so editing a pending profile keeps its place.
   */
  public void requestVerification(Instant now) {
    if (verificationStatus == VerificationStatus.UNVERIFIED
        || verificationStatus == VerificationStatus.REJECTED) {
      verificationStatus = VerificationStatus.PENDING;
      verificationRequestedAt = now;
    }
  }

  /** Admin verification (REQ-002 rule 2); false when it is already VERIFIED. */
  public boolean verify(Instant now) {
    if (verificationStatus == VerificationStatus.VERIFIED) {
      return false;
    }
    verificationStatus = VerificationStatus.VERIFIED;
    verifiedAt = now;
    return true;
  }

  /** Admin rejection (also revokes a verification); false when it is already REJECTED. */
  public boolean reject() {
    if (verificationStatus == VerificationStatus.REJECTED) {
      return false;
    }
    verificationStatus = VerificationStatus.REJECTED;
    verifiedAt = null;
    return true;
  }

  @PostLoad
  @PostPersist
  void markNotNew() {
    this.isNew = false;
  }

  @Override
  public Long getId() {
    return userId;
  }

  @Override
  public boolean isNew() {
    return isNew;
  }

  public Long getUserId() {
    return userId;
  }

  public String getAgencyName() {
    return agencyName;
  }

  public String getReraNumber() {
    return reraNumber;
  }

  public String getOfficeAddress() {
    return officeAddress;
  }

  public List<Long> getOperatingCityIds() {
    return List.copyOf(operatingCityIds);
  }

  public Integer getYearsExperience() {
    return yearsExperience;
  }

  public VerificationStatus getVerificationStatus() {
    return verificationStatus;
  }

  public Instant getVerifiedAt() {
    return verifiedAt;
  }

  public Instant getVerificationRequestedAt() {
    return verificationRequestedAt;
  }

  public String getBio() {
    return bio;
  }
}
