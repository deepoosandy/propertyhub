package com.propertyhub.subscription.api;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Implemented by the listing module (it owns {@code properties.featured_until}) so subscription can
 * check and feature listings without depending on listing (keeps the module graph acyclic, like
 * {@link UsageCounter}). Ids are internal: store them, never expose them.
 */
public interface FeaturedListingPort {

  /** The not-deleted listing with this public id posted by {@code userId}; empty otherwise. */
  Optional<FeatureTarget> findOwnListing(long userId, String publicId);

  /**
   * Sets {@code featured_until = max(now, featured_until) + duration} in the caller's transaction
   * (propagation MANDATORY). Returns the new end; empty when the listing is deleted.
   */
  Optional<Instant> feature(long propertyId, Duration duration, Instant now);

  /**
   * @param active ACTIVE status (only active listings may be featured)
   * @param featuredUntil current featured end, null when never featured
   */
  record FeatureTarget(long id, String publicId, boolean active, Instant featuredUntil) {}
}
