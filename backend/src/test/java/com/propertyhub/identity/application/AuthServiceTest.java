package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.identity.domain.OtpChallenge;
import com.propertyhub.identity.domain.OtpChallengeRepository;
import com.propertyhub.identity.domain.OtpPurpose;
import com.propertyhub.identity.domain.User;
import com.propertyhub.identity.domain.UserRepository;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.security.InMemoryRateLimiter;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.support.MutableClock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

class AuthServiceTest {

  private static final String PHONE = "+919876541234";
  private static final String IP = "203.0.113.7";
  private static final String CODE = "482913";

  private final MutableClock clock = MutableClock.startingAt("2026-12-03T10:00:00Z");
  private final OtpChallengeRepository challenges = mock(OtpChallengeRepository.class);
  private final UserRepository users = mock(UserRepository.class);
  private final OtpSender otpSender = mock(OtpSender.class);
  private final OtpCodeGenerator codeGenerator = mock(OtpCodeGenerator.class);
  private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
  private final AccessTokenIssuer accessTokens = mock(AccessTokenIssuer.class);
  private final ProfileService profiles = mock(ProfileService.class);
  private final IdentityProperties properties = IdentityTestProperties.defaults();

  private AuthService service;
  private DevOtpCode devCode;

  @BeforeEach
  void setUp() {
    devCode = null;
    service = newService();
    when(codeGenerator.generate()).thenReturn(CODE);
    when(challenges.findTopByPhoneOrderByCreatedAtDesc(anyString())).thenReturn(Optional.empty());
    when(accessTokens.issue(anyString(), any()))
        .thenReturn(new AccessTokenIssuer.AccessToken("access-jwt", 900));
    when(refreshTokens.issueNewFamily(any(), any(), any(), any()))
        .thenAnswer(inv ->
            new RefreshTokenService.Issued(
                11L, "raw-refresh", inv.getArgument(1), Duration.ofDays(30).toSeconds()));
    when(profiles.toView(any()))
        .thenReturn(
            new UserProfileView("U", null, PHONE, null, List.of("USER"), null, "en", null, null));
  }

  @SuppressWarnings("unchecked")
  private AuthService newService() {
    ObjectProvider<DevOtpCode> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenAnswer(inv -> devCode);
    return new AuthService(
        challenges,
        users,
        otpSender,
        codeGenerator,
        new AuthRateLimits(new InMemoryRateLimiter(clock), properties),
        refreshTokens,
        accessTokens,
        profiles,
        new AdminBootstrap(List.of()),
        properties,
        provider,
        clock);
  }

  private OtpChallenge requestAndCapture() {
    service.requestOtp(PHONE, OtpPurpose.LOGIN, IP);
    ArgumentCaptor<OtpChallenge> saved = ArgumentCaptor.forClass(OtpChallenge.class);
    verify(challenges).save(saved.capture());
    OtpChallenge challenge = saved.getValue();
    when(challenges.findByPublicIdForUpdate(challenge.getPublicId()))
        .thenReturn(Optional.of(challenge));
    return challenge;
  }

  private static User user(long id) {
    User user = User.registerWithPhone(PHONE, java.time.Instant.parse("2026-01-01T00:00:00Z"));
    ReflectionTestUtils.setField(user, "id", id);
    return user;
  }

  private static String codeOf(Throwable t) {
    return ((ApiException) t).getCode();
  }

  @Nested
  class RequestOtp {

    @Test
    void storesHashedChallengeAndSendsCode() {
      OtpChallengeResult result = service.requestOtp(PHONE, OtpPurpose.LOGIN, IP);

      assertThat(result.challengeId()).hasSize(26);
      assertThat(result.expiresInSeconds()).isEqualTo(300);
      assertThat(result.resendAfterSeconds()).isEqualTo(30);
      ArgumentCaptor<OtpChallenge> saved = ArgumentCaptor.forClass(OtpChallenge.class);
      verify(challenges).save(saved.capture());
      OtpChallenge challenge = saved.getValue();
      assertThat(challenge.getPublicId()).isEqualTo(result.challengeId());
      assertThat(challenge.getExpiresAt()).isEqualTo(clock.instant().plusSeconds(300));
      assertThat(challenge.codeMatches(CODE)).isTrue();
      assertThat(challenge.codeMatches("000000")).isFalse();
      assertThat(ReflectionTestUtils.getField(challenge, "codeHash")).isNotEqualTo(CODE);
      verify(otpSender).send(PHONE, CODE, OtpPurpose.LOGIN);
    }

    @Test
    void rejectsPurposesWithoutAFlowYet() {
      assertThatThrownBy(() -> service.requestOtp(PHONE, OtpPurpose.VERIFY_PHONE, IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_PURPOSE_NOT_SUPPORTED));
      verify(otpSender, never()).send(any(), any(), any());
    }

    @Test
    void enforcesResendCooldown() {
      OtpChallenge recent =
          OtpChallenge.issue(
              PHONE, OtpPurpose.LOGIN, CODE, IP, clock.instant().minusSeconds(10), clock.instant());
      when(challenges.findTopByPhoneOrderByCreatedAtDesc(PHONE)).thenReturn(Optional.of(recent));

      assertThatThrownBy(() -> service.requestOtp(PHONE, OtpPurpose.LOGIN, IP))
          .isInstanceOf(TooManyRequestsException.class)
          .satisfies(t -> {
            assertThat(codeOf(t)).isEqualTo(AuthService.OTP_RESEND_TOO_SOON);
            assertThat(((TooManyRequestsException) t).getRetryAfterSeconds()).isEqualTo(20);
          });
    }

    @Test
    void allowsResendAfterCooldown() {
      OtpChallenge old =
          OtpChallenge.issue(
              PHONE, OtpPurpose.LOGIN, CODE, IP, clock.instant().minusSeconds(31), clock.instant());
      when(challenges.findTopByPhoneOrderByCreatedAtDesc(PHONE)).thenReturn(Optional.of(old));

      assertThat(service.requestOtp(PHONE, OtpPurpose.LOGIN, IP).challengeId()).isNotBlank();
    }

    @Test
    void rateLimitsPerPhone() {
      for (int i = 0; i < 5; i++) {
        service.requestOtp(PHONE, OtpPurpose.LOGIN, "198.51.100." + i);
      }
      assertThatThrownBy(() -> service.requestOtp(PHONE, OtpPurpose.LOGIN, "198.51.100.99"))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthRateLimits.RATE_LIMITED));
    }

    @Test
    void rateLimitsPerIp() {
      for (int i = 0; i < 20; i++) {
        service.requestOtp(String.format("+9198765%05d", i), OtpPurpose.LOGIN, IP);
      }
      assertThatThrownBy(() -> service.requestOtp("+919999999999", OtpPurpose.LOGIN, IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthRateLimits.RATE_LIMITED));
    }
  }

  @Nested
  class VerifyOtp {

    @Test
    void createsAccountOnFirstLoginAndIssuesTokens() {
      OtpChallenge challenge = requestAndCapture();
      when(users.findByPhone(PHONE)).thenReturn(Optional.empty());
      when(users.save(any(User.class)))
          .thenAnswer(inv -> {
            User u = inv.getArgument(0);
            ReflectionTestUtils.setField(u, "id", 42L);
            return u;
          });

      AuthResult result = service.verifyOtp(challenge.getPublicId(), CODE, null, IP, "ua");

      assertThat(result.accessToken()).isEqualTo("access-jwt");
      assertThat(result.accessTokenExpiresIn()).isEqualTo(900);
      assertThat(result.refreshToken()).isEqualTo("raw-refresh");
      assertThat(result.client()).isEqualTo(ClientType.WEB);
      assertThat(challenge.isConsumed()).isTrue();
      ArgumentCaptor<User> created = ArgumentCaptor.forClass(User.class);
      verify(users).save(created.capture());
      assertThat(created.getValue().getPhone()).isEqualTo(PHONE);
      assertThat(created.getValue().getLastLoginAt()).isEqualTo(clock.instant());
      verify(refreshTokens).issueNewFamily(42L, ClientType.WEB, "ua", IP);
      verify(accessTokens).issue(created.getValue().getPublicId(), List.of("USER"));
    }

    @Test
    void signsInExistingUserWithRequestedClient() {
      OtpChallenge challenge = requestAndCapture();
      User existing = user(7L);
      when(users.findByPhone(PHONE)).thenReturn(Optional.of(existing));

      AuthResult result =
          service.verifyOtp(challenge.getPublicId(), CODE, ClientType.ANDROID, IP, null);

      assertThat(result.client()).isEqualTo(ClientType.ANDROID);
      verify(users, never()).save(any());
      verify(refreshTokens).issueNewFamily(7L, ClientType.ANDROID, null, IP);
    }

    @Test
    void unknownChallengeIsInvalid() {
      when(challenges.findByPublicIdForUpdate("nope")).thenReturn(Optional.empty());
      assertThatThrownBy(() -> service.verifyOtp("nope", CODE, null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
    }

    @Test
    void consumedChallengeCannotBeReused() {
      OtpChallenge challenge = requestAndCapture();
      when(users.findByPhone(PHONE)).thenReturn(Optional.of(user(7L)));
      service.verifyOtp(challenge.getPublicId(), CODE, null, IP, null);

      assertThatThrownBy(() -> service.verifyOtp(challenge.getPublicId(), CODE, null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
    }

    @Test
    void expiredChallengeIsRejected() {
      OtpChallenge challenge = requestAndCapture();
      clock.advance(Duration.ofMinutes(5));
      assertThatThrownBy(() -> service.verifyOtp(challenge.getPublicId(), CODE, null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_EXPIRED));
    }

    @Test
    void wrongCodesCountAttemptsUntilLocked() {
      OtpChallenge challenge = requestAndCapture();
      for (int i = 0; i < 5; i++) {
        assertThatThrownBy(
                () -> service.verifyOtp(challenge.getPublicId(), "000000", null, IP, null))
            .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
      }
      assertThat(challenge.getAttempts()).isEqualTo(5);

      assertThatThrownBy(() -> service.verifyOtp(challenge.getPublicId(), CODE, null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_ATTEMPTS_EXCEEDED));
      assertThat(challenge.isConsumed()).isFalse();
    }

    @Test
    void devCodeIsAcceptedOnlyWhenTheLocalBeanExists() {
      OtpChallenge challenge = requestAndCapture();
      when(users.findByPhone(PHONE)).thenReturn(Optional.of(user(7L)));
      assertThatThrownBy(() -> service.verifyOtp(challenge.getPublicId(), "123456", null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));

      devCode = new DevOtpCode("123456");
      AuthService localService = newService();
      AuthResult result = localService.verifyOtp(challenge.getPublicId(), "123456", null, IP, null);
      assertThat(result.accessToken()).isEqualTo("access-jwt");
    }

    @Test
    void blockedUserCannotSignIn() {
      OtpChallenge challenge = requestAndCapture();
      User blocked = user(7L);
      blocked.block();
      when(users.findByPhone(PHONE)).thenReturn(Optional.of(blocked));

      assertThatThrownBy(() -> service.verifyOtp(challenge.getPublicId(), CODE, null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.ACCOUNT_BLOCKED));
      verify(refreshTokens, never()).issueNewFamily(any(), any(), any(), any());
    }

    @Test
    void rateLimitsVerificationsPerIp() {
      when(challenges.findByPublicIdForUpdate(anyString())).thenReturn(Optional.empty());
      for (int i = 0; i < 30; i++) {
        assertThatThrownBy(() -> service.verifyOtp("x", CODE, null, IP, null))
            .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
      }
      assertThatThrownBy(() -> service.verifyOtp("x", CODE, null, IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthRateLimits.RATE_LIMITED));
    }
  }

  @Nested
  class Refresh {

    private final RefreshTokenService.Issued next =
        new RefreshTokenService.Issued(12L, "raw-next", ClientType.IOS, 2_592_000);

    @Test
    void rotatesAndIssuesNewAccessToken() {
      when(refreshTokens.rotate("raw", "ua", IP))
          .thenReturn(new RefreshTokenService.Rotated(7L, "FAMILY", next));
      when(users.findById(7L)).thenReturn(Optional.of(user(7L)));

      AuthResult result = service.refresh("raw", IP, "ua");

      assertThat(result.refreshToken()).isEqualTo("raw-next");
      assertThat(result.client()).isEqualTo(ClientType.IOS);
      assertThat(result.refreshTokenMaxAgeSeconds()).isEqualTo(2_592_000);
    }

    @Test
    void blockedUserLosesTheSession() {
      User blocked = user(7L);
      blocked.block();
      when(refreshTokens.rotate("raw", null, IP))
          .thenReturn(new RefreshTokenService.Rotated(7L, "FAMILY", next));
      when(users.findById(7L)).thenReturn(Optional.of(blocked));

      assertThatThrownBy(() -> service.refresh("raw", IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.ACCOUNT_BLOCKED));
      verify(refreshTokens).revokeFamily("FAMILY");
    }

    @Test
    void missingUserIsInvalid() {
      when(refreshTokens.rotate("raw", null, IP))
          .thenReturn(new RefreshTokenService.Rotated(7L, "FAMILY", next));
      when(users.findById(7L)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> service.refresh("raw", IP, null))
          .satisfies(
              t -> assertThat(codeOf(t)).isEqualTo(RefreshTokenService.REFRESH_TOKEN_INVALID));
    }

    @Test
    void rateLimitsPerIp() {
      when(refreshTokens.rotate(any(), any(), any()))
          .thenReturn(new RefreshTokenService.Rotated(7L, "FAMILY", next));
      when(users.findById(7L)).thenReturn(Optional.of(user(7L)));
      for (int i = 0; i < 60; i++) {
        service.refresh("raw", IP, null);
      }
      assertThatThrownBy(() -> service.refresh("raw", IP, null))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthRateLimits.RATE_LIMITED));
    }
  }

  @Nested
  class Logout {

    @Test
    void revokesTheCallersSession() {
      User existing = user(7L);
      when(users.findByPublicId(existing.getPublicId())).thenReturn(Optional.of(existing));

      service.logout(existing.getPublicId(), "raw");

      verify(refreshTokens).revoke("raw", 7L);
    }

    @Test
    void unknownUserIsANoOp() {
      when(users.findByPublicId("ghost")).thenReturn(Optional.empty());
      service.logout("ghost", "raw");
      verify(refreshTokens, never()).revoke(any(), eq(7L));
    }
  }

  @Nested
  class EnquiryOtp {

    private OtpChallenge enquiryChallenge() {
      service.requestOtp(PHONE, OtpPurpose.ENQUIRY, IP);
      ArgumentCaptor<OtpChallenge> saved = ArgumentCaptor.forClass(OtpChallenge.class);
      verify(challenges).save(saved.capture());
      OtpChallenge challenge = saved.getValue();
      when(challenges.findByPublicIdForUpdate(challenge.getPublicId()))
          .thenReturn(Optional.of(challenge));
      return challenge;
    }

    @Test
    void verifiesAndConsumesAnEnquiryOtpWithoutSigningIn() {
      OtpChallenge challenge = enquiryChallenge();
      verify(otpSender).send(PHONE, CODE, OtpPurpose.ENQUIRY);

      assertThat(service.verifyEnquiryOtp(challenge.getPublicId(), CODE, PHONE, IP))
          .isEqualTo(PHONE);
      assertThat(challenge.isConsumed()).isTrue();
      verify(users, never()).save(any());
      verify(refreshTokens, never()).issueNewFamily(any(), any(), any(), any());
      assertThatThrownBy(() -> service.verifyEnquiryOtp(challenge.getPublicId(), CODE, PHONE, IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
    }

    @Test
    void rejectsAnotherPhoneWithoutCountingAnAttempt() {
      OtpChallenge challenge = enquiryChallenge();
      assertThatThrownBy(
              () -> service.verifyEnquiryOtp(challenge.getPublicId(), CODE, "+919876540000", IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
      assertThat(challenge.getAttempts()).isZero();
      assertThat(challenge.isConsumed()).isFalse();
    }

    @Test
    void wrongCodeCountsAnAttempt() {
      OtpChallenge challenge = enquiryChallenge();
      assertThatThrownBy(
              () -> service.verifyEnquiryOtp(challenge.getPublicId(), "000000", PHONE, IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
      assertThat(challenge.getAttempts()).isEqualTo(1);
    }

    @Test
    void enquiryChallengeCannotSignIn() {
      OtpChallenge challenge = enquiryChallenge();
      assertThatThrownBy(() -> service.verifyOtp(challenge.getPublicId(), CODE, null, IP, "ua"))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
    }

    @Test
    void loginChallengeCannotVerifyAnEnquiry() {
      OtpChallenge challenge = requestAndCapture();
      assertThatThrownBy(() -> service.verifyEnquiryOtp(challenge.getPublicId(), CODE, PHONE, IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(AuthService.OTP_INVALID));
    }
  }
}
