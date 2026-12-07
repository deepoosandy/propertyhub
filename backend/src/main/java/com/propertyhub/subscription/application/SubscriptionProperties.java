package com.propertyhub.subscription.application;

import com.propertyhub.shared.security.RateLimitRule;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Subscription settings ({@code app.subscription}). {@code launchOfferEndsAt}: ISO instant when the
 * free Pro launch offer for verified brokers ends (env {@code LAUNCH_OFFER_ENDS_AT}, REQ-005 r2);
 * empty = no public launch yet, so the offer is running. Invalid values fail at startup. {@code
 * checkoutTtl}: unpaid checkouts are cancelled after it (REQ-005 r8, default 15 min). {@code
 * checkoutRateLimit}: checkouts per user (default 20 per hour).
 */
@ConfigurationProperties("app.subscription")
public record SubscriptionProperties(
    String launchOfferEndsAt, Duration checkoutTtl, RateLimitRule checkoutRateLimit) {

  @ConstructorBinding
  public SubscriptionProperties {
    if (launchOfferEndsAt != null && !launchOfferEndsAt.isBlank()) {
      Instant.parse(launchOfferEndsAt.strip());
    }
    checkoutTtl = checkoutTtl == null ? Duration.ofMinutes(15) : checkoutTtl;
    checkoutRateLimit =
        checkoutRateLimit == null ? new RateLimitRule(20, Duration.ofHours(1)) : checkoutRateLimit;
  }

  public SubscriptionProperties(String launchOfferEndsAt) {
    this(launchOfferEndsAt, null, null);
  }

  /** The offer end, or null when not set. */
  public Instant launchOfferEnd() {
    return launchOfferEndsAt == null || launchOfferEndsAt.isBlank()
        ? null
        : Instant.parse(launchOfferEndsAt.strip());
  }
}
