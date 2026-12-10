package com.propertyhub.identity.application;

import com.propertyhub.shared.security.RateLimitRule;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Identity settings (application.yml {@code app.identity}); no secrets here. */
@ConfigurationProperties("app.identity")
public record IdentityProperties(
    Otp otp, RefreshToken refreshToken, RefreshCookie refreshCookie, RateLimits rateLimit) {

  /**
   * {@code devCode} is honoured only in the local and staging profiles (see {@link
   * DevOtpCodeConfig}).
   */
  public record Otp(Duration ttl, int maxAttempts, Duration resendAfter, String devCode) {}

  public record RefreshToken(Duration ttl) {}

  public record RefreshCookie(String name, boolean secure) {}

  public record RateLimits(
      RateLimitRule otpRequestPerPhone,
      RateLimitRule otpRequestPerIp,
      RateLimitRule otpVerifyPerIp,
      RateLimitRule refreshPerIp) {}
}
