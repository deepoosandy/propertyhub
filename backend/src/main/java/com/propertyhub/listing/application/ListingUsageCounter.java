package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.subscription.api.UsageCounter;
import com.propertyhub.subscription.api.UsageMetric;
import org.springframework.stereotype.Component;

/** Listings counted against the plan limit (under review, active, paused; not deleted). */
@Component
class ListingUsageCounter implements UsageCounter {

  private final PropertyRepository properties;

  ListingUsageCounter(PropertyRepository properties) {
    this.properties = properties;
  }

  @Override
  public UsageMetric metric() {
    return UsageMetric.ACTIVE_LISTINGS;
  }

  @Override
  public long count(long userId) {
    return properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
        userId, Property.COUNTED_FOR_LIMIT);
  }
}
