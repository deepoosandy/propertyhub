package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.subscription.api.FeaturedListingPort;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Featured state of listings for the subscription module (REQ-005: boosts and allowance). */
@Component
class ListingFeatureAdapter implements FeaturedListingPort {

  private final PropertyRepository properties;

  ListingFeatureAdapter(PropertyRepository properties) {
    this.properties = properties;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<FeatureTarget> findOwnListing(long userId, String publicId) {
    return properties
        .findByPublicIdAndDeletedAtIsNull(publicId)
        .filter(p -> Objects.equals(p.getPostedByUserId(), userId))
        .map(p ->
            new FeatureTarget(
                p.getId(),
                p.getPublicId(),
                p.getStatus() == PropertyStatus.ACTIVE,
                p.getFeaturedUntil()));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Instant> feature(long propertyId, Duration duration, Instant now) {
    if (properties.extendFeatured(propertyId, now, duration.toSeconds()) == 0) {
      return Optional.empty();
    }
    return Optional.ofNullable(properties.findFeaturedUntil(propertyId));
  }
}
