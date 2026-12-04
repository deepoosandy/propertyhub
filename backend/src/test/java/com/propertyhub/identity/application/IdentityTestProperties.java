package com.propertyhub.identity.application;

import com.propertyhub.shared.security.RateLimitRule;
import java.time.Duration;

/** Same values as application.yml defaults. */
public final class IdentityTestProperties {

  private IdentityTestProperties() {}

  public static IdentityProperties defaults() {
    return new IdentityProperties(
        new IdentityProperties.Otp(Duration.ofMinutes(5), 5, Duration.ofSeconds(30), null),
        new IdentityProperties.RefreshToken(Duration.ofDays(30)),
        new IdentityProperties.RefreshCookie("refresh_token", true),
        new IdentityProperties.RateLimits(
            new RateLimitRule(5, Duration.ofHours(1)),
            new RateLimitRule(20, Duration.ofHours(1)),
            new RateLimitRule(30, Duration.ofMinutes(15)),
            new RateLimitRule(60, Duration.ofMinutes(15))));
  }
}
