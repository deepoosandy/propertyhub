package com.propertyhub.shared.security;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/** Fixed-window counters per key, held in this JVM only (single-instance deployment). */
@Component
public class InMemoryRateLimiter implements RateLimiter {

  private static final int CLEANUP_THRESHOLD = 10_000;

  private final Clock clock;
  private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();

  public InMemoryRateLimiter(Clock clock) {
    this.clock = clock;
  }

  @Override
  public Decision tryAcquire(String key, RateLimitRule rule) {
    long now = clock.millis();
    long windowMillis = rule.window().toMillis();
    if (windows.size() > CLEANUP_THRESHOLD) {
      windows.values().removeIf(w -> w.endsAt() <= now);
    }
    Window window =
        windows.compute(
            key,
            (k, current) ->
                current == null || current.endsAt() <= now
                    ? new Window(now + windowMillis, 1)
                    : new Window(current.endsAt(), current.count() + 1));
    if (window.count() <= rule.limit()) {
      return new Decision(true, 0);
    }
    long retryAfter = Math.max(1, (window.endsAt() - now + 999) / 1000);
    return new Decision(false, retryAfter);
  }

  private record Window(long endsAt, int count) {}
}
