package com.propertyhub.identity.domain;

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
 * Opaque refresh token (only its SHA-256 hash is stored). Tokens of one login session share a
 * {@code familyId}; every use rotates the token, and presenting a rotated token revokes the family.
 */
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private Long userId;

  @Column(name = "token_hash", nullable = false, updatable = false, columnDefinition = "char(64)")
  private String tokenHash;

  @Column(name = "family_id", nullable = false, updatable = false, columnDefinition = "char(26)")
  private String familyId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "client", nullable = false, length = 32)
  private ClientType client;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "revoked_at")
  private Instant revokedAt;

  @Column(name = "replaced_by_id")
  private Long replacedById;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "user_agent", length = 255)
  private String userAgent;

  @Column(name = "ip", length = 45)
  private String ip;

  protected RefreshToken() {}

  public static RefreshToken issue(
      Long userId,
      String tokenHash,
      String familyId,
      ClientType client,
      Instant now,
      Instant expiresAt,
      String userAgent,
      String ip) {
    RefreshToken token = new RefreshToken();
    token.userId = userId;
    token.tokenHash = tokenHash;
    token.familyId = familyId;
    token.client = client;
    token.createdAt = now;
    token.expiresAt = expiresAt;
    token.userAgent = userAgent;
    token.ip = ip;
    return token;
  }

  public boolean wasRotated() {
    return replacedById != null;
  }

  public boolean isRevoked() {
    return revokedAt != null;
  }

  public boolean isExpired(Instant now) {
    return !now.isBefore(expiresAt);
  }

  public void markReplacedBy(Long nextId, Instant now) {
    this.replacedById = nextId;
    this.revokedAt = now;
  }

  public Long getId() {
    return id;
  }

  public Long getUserId() {
    return userId;
  }

  public String getTokenHash() {
    return tokenHash;
  }

  public String getFamilyId() {
    return familyId;
  }

  public ClientType getClient() {
    return client;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public Instant getRevokedAt() {
    return revokedAt;
  }

  public Long getReplacedById() {
    return replacedById;
  }
}
