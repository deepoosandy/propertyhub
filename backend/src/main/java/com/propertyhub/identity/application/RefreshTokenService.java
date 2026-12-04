package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.identity.domain.RefreshToken;
import com.propertyhub.identity.domain.RefreshTokenRepository;
import com.propertyhub.shared.util.Hashing;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.shared.web.UnauthorizedException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Opaque refresh tokens: issue, rotate with reuse detection, revoke. Runs inside the caller's
 * transaction ({@link AuthService}); deliberately not transactional itself so a rejected token does
 * not mark the caller's transaction rollback-only (family revocation must commit).
 */
@Component
public class RefreshTokenService {

  public static final String REFRESH_TOKEN_INVALID = "REFRESH_TOKEN_INVALID";
  public static final String REFRESH_TOKEN_EXPIRED = "REFRESH_TOKEN_EXPIRED";
  public static final String REFRESH_TOKEN_REUSED = "REFRESH_TOKEN_REUSED";

  private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
  private static final int TOKEN_BYTES = 32;
  private static final int MAX_USER_AGENT = 255;

  private final RefreshTokenRepository tokens;
  private final IdentityProperties properties;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public RefreshTokenService(
      RefreshTokenRepository tokens, IdentityProperties properties, Clock clock) {
    this.tokens = tokens;
    this.properties = properties;
    this.clock = clock;
  }

  /** Starts a new token family (one login session). */
  public Issued issueNewFamily(Long userId, ClientType client, String userAgent, String ip) {
    return issue(userId, Ulid.generate(clock.millis()), client, userAgent, ip);
  }

  /**
   * Validates and rotates {@code rawToken}. Presenting an already rotated token revokes the whole
   * family and fails with {@code REFRESH_TOKEN_REUSED}.
   */
  public Rotated rotate(String rawToken, String userAgent, String ip) {
    if (rawToken == null || rawToken.isBlank()) {
      throw invalid();
    }
    Instant now = clock.instant();
    RefreshToken current =
        tokens.findByTokenHashForUpdate(Hashing.sha256Hex(rawToken)).orElseThrow(this::invalid);
    if (current.wasRotated()) {
      int revoked = tokens.revokeFamily(current.getFamilyId(), now);
      log.warn(
          "event=refresh_token_reuse family={} userId={} revoked={}",
          current.getFamilyId(),
          current.getUserId(),
          revoked);
      throw new UnauthorizedException(REFRESH_TOKEN_REUSED, "Refresh token was already used");
    }
    if (current.isRevoked()) {
      throw invalid();
    }
    if (current.isExpired(now)) {
      throw new UnauthorizedException(REFRESH_TOKEN_EXPIRED, "Refresh token expired");
    }
    Issued next =
        issue(current.getUserId(), current.getFamilyId(), current.getClient(), userAgent, ip);
    current.markReplacedBy(next.id(), now);
    return new Rotated(current.getUserId(), current.getFamilyId(), next);
  }

  /** Revokes the session (token family) of {@code rawToken} if it belongs to {@code userId}. */
  public void revoke(String rawToken, Long userId) {
    if (rawToken == null || rawToken.isBlank()) {
      return;
    }
    tokens
        .findByTokenHash(Hashing.sha256Hex(rawToken))
        .filter(token -> token.getUserId().equals(userId))
        .ifPresent(token -> tokens.revokeFamily(token.getFamilyId(), clock.instant()));
  }

  public void revokeFamily(String familyId) {
    tokens.revokeFamily(familyId, clock.instant());
  }

  private Issued issue(
      Long userId, String familyId, ClientType client, String userAgent, String ip) {
    Instant now = clock.instant();
    String raw = newRawToken();
    RefreshToken token =
        RefreshToken.issue(
            userId,
            Hashing.sha256Hex(raw),
            familyId,
            client,
            now,
            now.plus(properties.refreshToken().ttl()),
            truncate(userAgent),
            ip);
    RefreshToken saved = tokens.saveAndFlush(token);
    return new Issued(saved.getId(), raw, client, properties.refreshToken().ttl().toSeconds());
  }

  private String newRawToken() {
    byte[] bytes = new byte[TOKEN_BYTES];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static String truncate(String userAgent) {
    return userAgent == null || userAgent.length() <= MAX_USER_AGENT
        ? userAgent
        : userAgent.substring(0, MAX_USER_AGENT);
  }

  private UnauthorizedException invalid() {
    return new UnauthorizedException(REFRESH_TOKEN_INVALID, "Refresh token is not valid");
  }

  public record Issued(Long id, String rawToken, ClientType client, long maxAgeSeconds) {}

  public record Rotated(Long userId, String familyId, Issued next) {}
}
