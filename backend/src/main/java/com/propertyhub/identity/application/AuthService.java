package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.identity.domain.OtpChallenge;
import com.propertyhub.identity.domain.OtpChallengeRepository;
import com.propertyhub.identity.domain.OtpPurpose;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.PhoneMasking;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.shared.web.UnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Phone + OTP sign-in, refresh-token rotation and logout (ADR-006). */
@Service
public class AuthService {

  public static final String OTP_INVALID = "OTP_INVALID";
  public static final String OTP_EXPIRED = "OTP_EXPIRED";
  public static final String OTP_ATTEMPTS_EXCEEDED = "OTP_ATTEMPTS_EXCEEDED";
  public static final String OTP_RESEND_TOO_SOON = "OTP_RESEND_TOO_SOON";
  public static final String OTP_PURPOSE_NOT_SUPPORTED = "OTP_PURPOSE_NOT_SUPPORTED";
  public static final String ACCOUNT_BLOCKED = "ACCOUNT_BLOCKED";

  private static final Logger log = LoggerFactory.getLogger(AuthService.class);

  private final OtpChallengeRepository challenges;
  private final UserRepository users;
  private final OtpSender otpSender;
  private final OtpCodeGenerator codeGenerator;
  private final AuthRateLimits rateLimits;
  private final RefreshTokenService refreshTokens;
  private final AccessTokenIssuer accessTokens;
  private final ProfileService profiles;
  private final AdminBootstrap adminBootstrap;
  private final IdentityProperties.Otp otpSettings;
  private final Optional<DevOtpCode> devOtpCode;
  private final Clock clock;

  public AuthService(
      OtpChallengeRepository challenges,
      UserRepository users,
      OtpSender otpSender,
      OtpCodeGenerator codeGenerator,
      AuthRateLimits rateLimits,
      RefreshTokenService refreshTokens,
      AccessTokenIssuer accessTokens,
      ProfileService profiles,
      AdminBootstrap adminBootstrap,
      IdentityProperties properties,
      ObjectProvider<DevOtpCode> devOtpCode,
      Clock clock) {
    this.challenges = challenges;
    this.users = users;
    this.otpSender = otpSender;
    this.codeGenerator = codeGenerator;
    this.rateLimits = rateLimits;
    this.refreshTokens = refreshTokens;
    this.accessTokens = accessTokens;
    this.profiles = profiles;
    this.adminBootstrap = adminBootstrap;
    this.otpSettings = properties.otp();
    this.devOtpCode = Optional.ofNullable(devOtpCode.getIfAvailable());
    this.clock = clock;
  }

  /** Sends an OTP. The response does not reveal whether an account exists for the phone. */
  @Transactional
  public OtpChallengeResult requestOtp(String phone, OtpPurpose purpose, String ip) {
    if (purpose != OtpPurpose.LOGIN && purpose != OtpPurpose.ENQUIRY) {
      throw new BadRequestException(
          OTP_PURPOSE_NOT_SUPPORTED, "Only LOGIN and ENQUIRY OTPs can be requested at the moment");
    }
    Instant now = clock.instant();
    Duration resendAfter = otpSettings.resendAfter();
    challenges
        .findTopByPhoneOrderByCreatedAtDesc(phone)
        .map(last -> Duration.between(now, last.getCreatedAt().plus(resendAfter)))
        .filter(wait -> wait.isPositive())
        .ifPresent(wait -> {
          throw new TooManyRequestsException(
              OTP_RESEND_TOO_SOON,
              "Please wait before requesting another OTP",
              Math.max(1, wait.toSeconds()));
        });
    rateLimits.checkOtpRequest(phone, ip);

    String code = codeGenerator.generate();
    OtpChallenge challenge =
        OtpChallenge.issue(phone, purpose, code, ip, now, now.plus(otpSettings.ttl()));
    challenges.save(challenge);
    otpSender.send(phone, code, purpose);
    log.info("event=otp_requested phone={} purpose={}", PhoneMasking.mask(phone), purpose);
    return new OtpChallengeResult(
        challenge.getPublicId(), otpSettings.ttl().toSeconds(), resendAfter.toSeconds());
  }

  /**
   * Verifies a LOGIN OTP and signs in, creating the account on first login. Failed attempts are
   * committed (no rollback on 400) so the attempt counter holds.
   */
  @Transactional(noRollbackFor = BadRequestException.class)
  public AuthResult verifyOtp(
      String challengeId, String code, ClientType client, String ip, String userAgent) {
    rateLimits.checkOtpVerify(ip);
    Instant now = clock.instant();
    OtpChallenge challenge = consumeChallenge(challengeId, code, OtpPurpose.LOGIN, null, now);

    User user =
        users
            .findByPhone(challenge.getPhone())
            .orElseGet(() -> users.save(User.registerWithPhone(challenge.getPhone(), now)));
    if (!user.isActive()) {
      throw new ForbiddenException(ACCOUNT_BLOCKED, "Account is not active");
    }
    user.recordLogin(now);
    adminBootstrap.apply(user);
    users.flush();

    ClientType effectiveClient = client == null ? ClientType.WEB : client;
    RefreshTokenService.Issued refresh =
        refreshTokens.issueNewFamily(user.getId(), effectiveClient, userAgent, ip);
    log.info("event=login_success userId={} client={}", user.getPublicId(), effectiveClient);
    return authResult(user, refresh);
  }

  /**
   * Verifies and consumes an ENQUIRY OTP sent to {@code phone} and returns that phone. Failed
   * attempts are committed (no rollback on 400) so the attempt counter holds.
   */
  @Transactional(noRollbackFor = BadRequestException.class)
  public String verifyEnquiryOtp(String challengeId, String code, String phone, String ip) {
    rateLimits.checkOtpVerify(ip);
    return consumeChallenge(challengeId, code, OtpPurpose.ENQUIRY, phone, clock.instant())
        .getPhone();
  }

  /** One OTP check for every purpose; {@code phone} null = any phone. */
  private OtpChallenge consumeChallenge(
      String challengeId, String code, OtpPurpose purpose, String phone, Instant now) {
    OtpChallenge challenge =
        challenges
            .findByPublicIdForUpdate(challengeId)
            .filter(c -> c.getPurpose() == purpose && !c.isConsumed())
            .filter(c -> phone == null || c.getPhone().equals(phone))
            .orElseThrow(() -> new BadRequestException(OTP_INVALID, "OTP is not valid"));
    if (challenge.isExpired(now)) {
      throw new BadRequestException(OTP_EXPIRED, "OTP has expired");
    }
    if (challenge.getAttempts() >= otpSettings.maxAttempts()) {
      throw new BadRequestException(OTP_ATTEMPTS_EXCEEDED, "Too many wrong attempts");
    }
    challenge.registerAttempt();
    boolean matches =
        challenge.codeMatches(code) || devOtpCode.map(dev -> dev.matches(code)).orElse(false);
    if (!matches) {
      log.info(
          "event=otp_mismatch phone={} purpose={} attempts={}",
          PhoneMasking.mask(challenge.getPhone()),
          purpose,
          challenge.getAttempts());
      throw new BadRequestException(OTP_INVALID, "OTP is not valid");
    }
    challenge.consume(now);
    return challenge;
  }

  /** Rotates the refresh token; reuse of a rotated token revokes the session (committed). */
  @Transactional(noRollbackFor = UnauthorizedException.class)
  public AuthResult refresh(String rawRefreshToken, String ip, String userAgent) {
    rateLimits.checkRefresh(ip);
    RefreshTokenService.Rotated rotated = refreshTokens.rotate(rawRefreshToken, userAgent, ip);
    User user =
        users
            .findById(rotated.userId())
            .orElseThrow(() ->
                new UnauthorizedException(
                    RefreshTokenService.REFRESH_TOKEN_INVALID, "Refresh token is not valid"));
    if (!user.isActive()) {
      refreshTokens.revokeFamily(rotated.familyId());
      throw new UnauthorizedException(ACCOUNT_BLOCKED, "Account is not active");
    }
    return authResult(user, rotated.next());
  }

  /** Revokes the caller's session identified by the refresh token (if supplied). */
  @Transactional
  public void logout(String userPublicId, String rawRefreshToken) {
    users
        .findByPublicId(userPublicId)
        .ifPresent(user -> refreshTokens.revoke(rawRefreshToken, user.getId()));
  }

  private AuthResult authResult(User user, RefreshTokenService.Issued refresh) {
    AccessTokenIssuer.AccessToken access =
        accessTokens.issue(
            user.getPublicId(), user.getRoles().stream().map(Role::name).sorted().toList());
    return new AuthResult(
        access.value(),
        access.expiresInSeconds(),
        refresh.rawToken(),
        refresh.maxAgeSeconds(),
        refresh.client(),
        profiles.toView(user));
  }
}
