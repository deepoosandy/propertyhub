package com.propertyhub.shared.security;

/** Abuse protection counter. In-memory now; swap for a shared store when scaling out. */
public interface RateLimiter {

  /** Counts one hit for {@code key}; denies once {@code rule.limit()} is exceeded in the window. */
  Decision tryAcquire(String key, RateLimitRule rule);

  record Decision(boolean allowed, long retryAfterSeconds) {}
}
