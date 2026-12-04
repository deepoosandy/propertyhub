package com.propertyhub.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.support.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class InMemoryRateLimiterTest {

  private final MutableClock clock = MutableClock.startingAt("2026-12-03T10:00:00Z");
  private final InMemoryRateLimiter limiter = new InMemoryRateLimiter(clock);
  private final RateLimitRule rule = new RateLimitRule(3, Duration.ofMinutes(1));

  @Test
  void allowsUpToTheLimitPerWindowAndKey() {
    for (int i = 0; i < 3; i++) {
      assertThat(limiter.tryAcquire("a", rule).allowed()).isTrue();
    }
    RateLimiter.Decision denied = limiter.tryAcquire("a", rule);
    assertThat(denied.allowed()).isFalse();
    assertThat(denied.retryAfterSeconds()).isEqualTo(60);
    assertThat(limiter.tryAcquire("b", rule).allowed()).isTrue();

    clock.advance(Duration.ofSeconds(45));
    assertThat(limiter.tryAcquire("a", rule).retryAfterSeconds()).isEqualTo(15);

    clock.advance(Duration.ofSeconds(15));
    assertThat(limiter.tryAcquire("a", rule).allowed()).isTrue();
  }

  @Test
  void rejectsInvalidRules() {
    assertThatThrownBy(() -> new RateLimitRule(0, Duration.ofMinutes(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RateLimitRule(1, Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
