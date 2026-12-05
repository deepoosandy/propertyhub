package com.propertyhub.identity.domain;

import com.propertyhub.shared.persistence.BaseEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "users")
public class User extends BaseEntity {

  public static final String DEFAULT_LANGUAGE = "en";

  @Column(name = "phone", length = 16)
  private String phone;

  @Column(name = "phone_verified_at")
  private Instant phoneVerifiedAt;

  @Column(name = "email", length = 254)
  private String email;

  @Column(name = "email_verified_at")
  private Instant emailVerifiedAt;

  @Column(name = "full_name", length = 100)
  private String fullName;

  @Column(name = "avatar_media_id")
  private Long avatarMediaId;

  /** location module city id; no FK across modules. */
  @Column(name = "preferred_city_id")
  private Long preferredCityId;

  @Column(name = "preferred_language", nullable = false, length = 8)
  private String preferredLanguage = DEFAULT_LANGUAGE;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "status", nullable = false, length = 32)
  private UserStatus status = UserStatus.ACTIVE;

  @Column(name = "last_login_at")
  private Instant lastLoginAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "role", nullable = false, length = 32)
  private Set<Role> roles = new HashSet<>();

  protected User() {}

  /** First OTP login: the phone is verified by the OTP itself. */
  public static User registerWithPhone(String phone, Instant now) {
    User user = new User();
    user.phone = phone;
    user.phoneVerifiedAt = now;
    user.roles.add(Role.USER);
    return user;
  }

  public boolean isActive() {
    return status == UserStatus.ACTIVE && deletedAt == null;
  }

  public void recordLogin(Instant now) {
    lastLoginAt = now;
    if (phoneVerifiedAt == null) {
      phoneVerifiedAt = now;
    }
  }

  public void changeFullName(String fullName) {
    this.fullName = fullName == null || fullName.isBlank() ? null : fullName.trim();
  }

  /** A new email address is unverified until confirmed. */
  public void changeEmail(String email) {
    if (email != null && !email.equals(this.email)) {
      this.email = email;
      this.emailVerifiedAt = null;
    }
  }

  public void changePreferredCity(Long cityId) {
    this.preferredCityId = cityId;
  }

  public void changePreferredLanguage(String language) {
    this.preferredLanguage = language;
  }

  public void block() {
    this.status = UserStatus.BLOCKED;
  }

  public void grantRole(Role role) {
    roles.add(role);
  }

  public void revokeRole(Role role) {
    roles.remove(role);
  }

  public String getPhone() {
    return phone;
  }

  public Instant getPhoneVerifiedAt() {
    return phoneVerifiedAt;
  }

  public String getEmail() {
    return email;
  }

  public Instant getEmailVerifiedAt() {
    return emailVerifiedAt;
  }

  public String getFullName() {
    return fullName;
  }

  public Long getAvatarMediaId() {
    return avatarMediaId;
  }

  public Long getPreferredCityId() {
    return preferredCityId;
  }

  public String getPreferredLanguage() {
    return preferredLanguage;
  }

  public UserStatus getStatus() {
    return status;
  }

  public Instant getLastLoginAt() {
    return lastLoginAt;
  }

  public Set<Role> getRoles() {
    return roles.isEmpty()
        ? Collections.emptySet()
        : Collections.unmodifiableSet(EnumSet.copyOf(roles));
  }
}
