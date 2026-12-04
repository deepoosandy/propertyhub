package com.propertyhub.identity.application;

import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.shared.security.RateLimiter;
import com.propertyhub.shared.web.TooManyRequestsException;
import org.springframework.stereotype.Component;

/** Rate limits for /auth endpoints: per phone and per client IP. */
@Component
public class AuthRateLimits {

  public static final String RATE_LIMITED = "RATE_LIMITED";

  private final RateLimiter limiter;
  private final IdentityProperties.RateLimits rules;

  public AuthRateLimits(RateLimiter limiter, IdentityProperties properties) {
    this.limiter = limiter;
    this.rules = properties.rateLimit();
  }

  public void checkOtpRequest(String phone, String ip) {
    check("otp-request:phone:" + phone, rules.otpRequestPerPhone());
    check("otp-request:ip:" + ipKey(ip), rules.otpRequestPerIp());
  }

  public void checkOtpVerify(String ip) {
    check("otp-verify:ip:" + ipKey(ip), rules.otpVerifyPerIp());
  }

  public void checkRefresh(String ip) {
    check("refresh:ip:" + ipKey(ip), rules.refreshPerIp());
  }

  private void check(String key, RateLimitRule rule) {
    RateLimiter.Decision decision = limiter.tryAcquire(key, rule);
    if (!decision.allowed()) {
      throw new TooManyRequestsException(
          RATE_LIMITED, "Too many requests, retry later", decision.retryAfterSeconds());
    }
  }

  private static String ipKey(String ip) {
    return ip == null || ip.isBlank() ? "unknown" : ip;
  }
}
