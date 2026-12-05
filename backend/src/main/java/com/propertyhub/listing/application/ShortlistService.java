package com.propertyhub.listing.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.domain.ListingErrors;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.ShortlistRepository;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.UnauthorizedException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A user's shortlist: idempotent add/remove, capped size, newest saved first. */
@Service
@Transactional
public class ShortlistService {

  private final ShortlistRepository shortlists;
  private final PropertyRepository properties;
  private final IdentityApi identity;
  private final ListingViewAssembler views;
  private final ListingProperties settings;
  private final Clock clock;

  public ShortlistService(
      ShortlistRepository shortlists,
      PropertyRepository properties,
      IdentityApi identity,
      ListingViewAssembler views,
      ListingProperties settings,
      Clock clock) {
    this.shortlists = shortlists;
    this.properties = properties;
    this.identity = identity;
    this.views = views;
    this.settings = settings;
    this.clock = clock;
  }

  /**
   * Only ACTIVE listings (same visibility as public details); a listing already saved is a no-op.
   * The cap counts saved listings that are not deleted.
   */
  public void add(String callerPublicId, String publicId) {
    Long userId = callerId(callerPublicId);
    Property property =
        properties
            .findByPublicIdAndDeletedAtIsNull(publicId)
            .filter(p -> p.getStatus() == PropertyStatus.ACTIVE)
            .orElseThrow(
                () -> new NotFoundException(ListingErrors.LISTING_NOT_FOUND, "Listing not found"));
    if (shortlists.existsByUserIdAndPropertyId(userId, property.getId())) {
      return;
    }
    // Soft cap: two concurrent adds may both pass this check and exceed it by one each (accepted).
    if (shortlists.countVisible(userId) >= settings.shortlistMax()) {
      throw new ConflictException(
          ListingErrors.SHORTLIST_FULL,
          "A shortlist holds at most " + settings.shortlistMax() + " listings");
    }
    shortlists.insertIfAbsent(userId, property.getId(), clock.instant());
  }

  /** Idempotent: unknown listings or listings not in the shortlist are ignored. */
  public void remove(String callerPublicId, String publicId) {
    Long userId = callerId(callerPublicId);
    properties
        .findByPublicIdAndDeletedAtIsNull(publicId)
        .ifPresent(p -> shortlists.deleteEntry(userId, p.getId()));
  }

  /** Any status (so clients can grey out sold or paused ones), never deleted listings. */
  @Transactional(readOnly = true)
  public PageResponse<PropertySummaryView> list(String callerPublicId, int page, int size) {
    Long userId = callerId(callerPublicId);
    Page<Long> ids = shortlists.findVisiblePropertyIds(userId, PageRequest.of(page, size));
    List<PropertySummaryView> items = views.summaries(inOrder(ids.getContent()), userId);
    return new PageResponse<>(
        items, ids.getNumber(), ids.getSize(), ids.getTotalElements(), ids.getTotalPages());
  }

  private List<Property> inOrder(List<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    Map<Long, Property> byId =
        properties.findAllById(ids).stream()
            .collect(Collectors.toMap(Property::getId, Function.identity()));
    return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
  }

  private Long callerId(String callerPublicId) {
    return identity
        .findActiveUserId(callerPublicId)
        .orElseThrow(UnauthorizedException::authenticationRequired);
  }
}
