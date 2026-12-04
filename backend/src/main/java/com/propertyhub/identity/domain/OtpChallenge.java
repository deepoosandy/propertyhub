package com.propertyhub.identity.domain;

import com.propertyhub.shared.util.Hashing;
import com.propertyhub.shared.util.Ulid;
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

/** One OTP sent to a phone. Only a salted SHA-256 hash of the code is stored. */
@Entity
@Table(name = "otp_challenges")
public class OtpChallenge {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "public_id", nullable = false, updatable = false, columnDefinition = "char(26)")
  private String publicId;

  @Column(name = "phone", nullable = false, length = 16)
  private String phone;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Column(name = "purpose", nullable = false, length = 32)
  private OtpPurpose purpose;

  @Column(name = "code_hash", nullable = false, columnDefinition = "char(64)")
  private String codeHash;

  @Column(name = "attempts", nullable = false)
  private int attempts;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "consumed_at")
  private Instant consumedAt;

  @Column(name = "request_ip", length = 45)
  private String requestIp;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected OtpChallenge() {}

  public static OtpChallenge issue(
      String phone,
      OtpPurpose purpose,
      String code,
      String requestIp,
      Instant now,
      Instant expiresAt) {
    OtpChallenge challenge = new OtpChallenge();
    challenge.publicId = Ulid.generate(now.toEpochMilli());
    challenge.phone = phone;
    challenge.purpose = purpose;
    challenge.codeHash = hash(challenge.publicId, code);
    challenge.requestIp = requestIp;
    challenge.createdAt = now;
    challenge.expiresAt = expiresAt;
    return challenge;
  }

  public boolean codeMatches(String code) {
    return Hashing.matches(codeHash, hash(publicId, code));
  }

  public boolean isExpired(Instant now) {
    return !now.isBefore(expiresAt);
  }

  public boolean isConsumed() {
    return consumedAt != null;
  }

  public void registerAttempt() {
    attempts++;
  }

  public void consume(Instant now) {
    consumedAt = now;
  }

  private static String hash(String salt, String code) {
    return Hashing.sha256Hex(salt + ":" + code);
  }

  public String getPublicId() {
    return publicId;
  }

  public String getPhone() {
    return phone;
  }

  public OtpPurpose getPurpose() {
    return purpose;
  }

  public int getAttempts() {
    return attempts;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
