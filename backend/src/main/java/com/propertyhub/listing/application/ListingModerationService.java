package com.propertyhub.listing.application;

import com.propertyhub.listing.api.ListingDecision;
import com.propertyhub.listing.api.ListingModerationApi;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.api.ModeratedListing;
import com.propertyhub.listing.domain.ListingErrors;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.GlobalExceptionHandler;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moderator side of the listing state machine (REQ-002) and listing expiry. Role checks are done by
 * the moderation module; every write uses the entity's optimistic lock.
 */
@Service
@Transactional
public class ListingModerationService implements ListingModerationApi {

  private final PropertyRepository properties;
  private final LocationApi location;
  private final ListingViewAssembler views;
  private final Clock clock;

  public ListingModerationService(
      PropertyRepository properties,
      LocationApi location,
      ListingViewAssembler views,
      Clock clock) {
    this.properties = properties;
    this.location = location;
    this.views = views;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<PropertySummaryView> reviewQueue(
      String status, String citySlug, int page, int size) {
    PropertyStatus wanted = parseStatus(status);
    Pageable pageable =
        PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "submittedAt", "id"));
    Page<Property> result;
    if (citySlug == null || citySlug.isBlank()) {
      result = properties.findByStatusAndDeletedAtIsNull(wanted, pageable);
    } else {
      Optional<CityRef> city = location.findActiveCityBySlug(citySlug.strip());
      if (city.isEmpty()) {
        return new PageResponse<>(List.of(), page, size, 0, 0);
      }
      result =
          properties.findByStatusAndCityIdAndDeletedAtIsNull(wanted, city.get().id(), pageable);
    }
    return new PageResponse<>(
        views.summaries(result.getContent()),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  @Override
  public ModeratedListing decide(ListingDecision d) {
    Property property =
        properties
            .findByPublicIdAndDeletedAtIsNull(d.publicId())
            .orElseThrow(
                () -> new NotFoundException(ListingErrors.LISTING_NOT_FOUND, "Listing not found"));
    if (property.isPostedBy(d.moderatorUserId())) {
      throw new ForbiddenException(
          ListingErrors.SELF_MODERATION_NOT_ALLOWED,
          "Another moderator must decide on your own listing");
    }
    if (d.expectedVersion() != null && d.expectedVersion() != property.getVersion()) {
      throw new ConflictException(
          ListingErrors.VERSION_CONFLICT, "The listing was changed by someone else; reload it");
    }
    Instant now = clock.instant();
    switch (d.type()) {
      case APPROVE ->
          property.approve(now, location.findListingExpiryDays(property.getCityId()).orElse(null));
      case REJECT -> property.reject(d.reasonCode(), d.note());
      case SUSPEND -> property.suspend();
      case REINSTATE -> property.reinstate(now);
    }
    properties.flush();
    return new ModeratedListing(
        property.getId(), property.getPublicId(), property.getStatus().name());
  }

  /**
   * Expires one batch of ACTIVE listings whose {@code expires_at} has passed; returns how many
   * changed. Idempotent: a second (or concurrent) run finds nothing left to change.
   */
  public int expireBatch(Instant now, int batchSize) {
    List<Long> ids =
        properties.findIdsToExpire(PropertyStatus.ACTIVE, now, PageRequest.of(0, batchSize));
    if (ids.isEmpty()) {
      return 0;
    }
    return properties.expire(ids, PropertyStatus.ACTIVE, PropertyStatus.EXPIRED, now);
  }

  private static PropertyStatus parseStatus(String status) {
    if (status == null || status.isBlank()) {
      return PropertyStatus.PENDING_REVIEW;
    }
    PropertyStatus parsed;
    try {
      parsed = PropertyStatus.valueOf(status);
    } catch (IllegalArgumentException e) {
      throw new BadRequestException(
          GlobalExceptionHandler.VALIDATION_FAILED, "Unknown listing status " + status);
    }
    if (parsed == PropertyStatus.DRAFT) {
      throw new BadRequestException(
          GlobalExceptionHandler.VALIDATION_FAILED, "Drafts are private to their poster");
    }
    return parsed;
  }
}
