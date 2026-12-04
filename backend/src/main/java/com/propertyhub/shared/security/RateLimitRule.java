package com.propertyhub.shared.security;

import java.time.Duration;

/** At most {@code limit} hits per {@code window}. */
public record RateLimitRule(int limit, Duration window) {

  public RateLimitRule {
    if (limit < 1 || window == null || window.isZero() || window.isNegative()) {
      throw new IllegalArgumentException("Rate limit needs limit >= 1 and a positive window");
    }
  }
}
