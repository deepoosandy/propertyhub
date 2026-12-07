package com.propertyhub.listing.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ListingViews.PropertyDetailView;
import com.propertyhub.listing.domain.Amenity;
import com.propertyhub.listing.domain.AmenityRepository;
import com.propertyhub.listing.domain.ListingContent;
import com.propertyhub.listing.domain.ListingErrors;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.Pricing;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyPhoto;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.StatusAction;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocalityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.media.api.MediaApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.BusinessRuleException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.subscription.api.PlanEntitlements;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Poster use cases of REQ-002: create, edit, photos, submit, status changes, soft delete, my
 * listings and the details view. Ownership is checked here: other users get 404 (no leak).
 */
@Service
@Transactional
public class ListingService {

  static final Set<String> STAFF_ROLES = Set.of("MODERATOR", "ADMIN");

  private final PropertyRepository properties;
  private final AmenityRepository amenities;
  private final IdentityApi identity;
  private final LocationApi location;
  private final MediaApi media;
  private final ListingViewAssembler views;
  private final EntitlementApi entitlements;
  private final Clock clock;

  public ListingService(
      PropertyRepository properties,
      AmenityRepository amenities,
      IdentityApi identity,
      LocationApi location,
      MediaApi media,
      ListingViewAssembler views,
      EntitlementApi entitlements,
      Clock clock) {
    this.properties = properties;
    this.amenities = amenities;
    this.identity = identity;
    this.location = location;
    this.media = media;
    this.views = views;
    this.entitlements = entitlements;
    this.clock = clock;
  }

  /** New listing as DRAFT; poster type from the caller's roles; brokers must be verified. */
  public PropertyDetailView create(String callerPublicId, PropertyInput input) {
    UserRef user = callerRef(callerPublicId);
    requireVerifiedIfBroker(user);
    Resolved r = resolve(input);
    Property property =
        Property.draft(user.id(), posterTypeOf(user), r.content(), pricing(input), r.slug());
    properties.saveAndFlush(property);
    return views.detail(property, true, user.id());
  }

  /** Full replacement; optimistic locking via {@code version}. Live listings may go to review. */
  public PropertyDetailView update(String callerPublicId, String publicId, PropertyInput input) {
    Property property = owned(callerId(callerPublicId), publicId);
    if (input.version() == null) {
      throw new BadRequestException(
          ListingErrors.VERSION_REQUIRED, "version is required on update");
    }
    if (input.version() != property.getVersion()) {
      throw new ConflictException(
          ListingErrors.VERSION_CONFLICT, "The listing was changed by someone else; reload it");
    }
    Resolved r = resolve(input);
    PropertyStatus before = property.getStatus();
    property.edit(r.content(), pricing(input), r.slug());
    stampIfSentToReview(property, before);
    properties.flush();
    return views.detail(property, true, property.getPostedByUserId());
  }

  /** Sets the ordered photos from the caller's own uploads; first image is cover by default. */
  public PropertyDetailView replacePhotos(
      String callerPublicId, String publicId, List<PhotoInput> items) {
    Long userId = callerId(callerPublicId);
    Property property = owned(userId, publicId);
    Set<String> ids = new LinkedHashSet<>();
    for (PhotoInput item : items) {
      if (!ids.add(item.mediaId())) {
        throw new BadRequestException(
            ListingErrors.DUPLICATE_MEDIA, "Media " + item.mediaId() + " is listed twice");
      }
    }
    long covers = items.stream().filter(i -> Boolean.TRUE.equals(i.isCover())).count();
    if (covers > 1) {
      throw new BadRequestException(ListingErrors.MULTIPLE_COVERS, "Only one cover image allowed");
    }
    Map<String, MediaAssetRef> assets =
        ids.isEmpty()
            ? Map.of()
            : media.findByPublicIds(ids).stream()
                .collect(Collectors.toMap(MediaAssetRef::publicId, Function.identity()));
    List<PropertyPhoto> photos = new ArrayList<>();
    for (int i = 0; i < items.size(); i++) {
      PhotoInput item = items.get(i);
      MediaAssetRef asset = assets.get(item.mediaId());
      if (asset == null || !userId.equals(asset.ownerUserId())) {
        throw new BusinessRuleException(
            ListingErrors.MEDIA_NOT_OWNED,
            "Media " + item.mediaId() + " is not one of your uploaded images");
      }
      boolean cover = covers == 0 ? i == 0 : Boolean.TRUE.equals(item.isCover());
      photos.add(new PropertyPhoto(asset.id(), i, cover, item.caption()));
    }
    PropertyStatus before = property.getStatus();
    property.replacePhotos(photos);
    stampIfSentToReview(property, before);
    properties.flush();
    return views.detail(property, true, property.getPostedByUserId());
  }

  /**
   * DRAFT/REJECTED → PENDING_REVIEW, after broker verification and the owner listing limit. The
   * poster type is re-evaluated from the current roles (a former broker is limited like an owner).
   *
   * <p>Concurrency: the poster's listing rows are locked first, so concurrent submits by one poster
   * run one after the other; READ_COMMITTED makes the reads after the lock see the winner's commit.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public PropertyDetailView submit(String callerPublicId, String publicId) {
    return enterReview(callerPublicId, publicId, false);
  }

  /**
   * Poster status actions. RENEW (EXPIRED → PENDING_REVIEW, REQ-002 rule 6) takes the submit path:
   * per-poster lock, broker verification and plan limit.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public PropertyDetailView changeStatus(
      String callerPublicId, String publicId, StatusAction action) {
    if (action == StatusAction.RENEW) {
      return enterReview(callerPublicId, publicId, true);
    }
    Property property = owned(callerId(callerPublicId), publicId);
    property.apply(action);
    properties.flush();
    return views.detail(property, true, property.getPostedByUserId());
  }

  private PropertyDetailView enterReview(String callerPublicId, String publicId, boolean renew) {
    Long userId = callerId(callerPublicId);
    properties.lockAllOfPoster(userId);
    Property property = owned(userId, publicId);
    if (renew) {
      property.requireRenewable();
    } else {
      property.requireSubmittable();
    }
    UserRef user = identity.findUser(userId).orElseThrow(ListingService::unauthorized);
    requireVerifiedIfBroker(user);
    PosterType posterType = posterTypeOf(user);
    // REQ-005: the effective plan's limit, for owners and brokers alike (null = unlimited).
    Integer limit = entitlements.effectivePlan(userId).maxActiveListings();
    if (limit != null) {
      long counted =
          properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
              userId, Property.COUNTED_FOR_LIMIT);
      // Counted before the transition: this listing is still DRAFT/REJECTED/EXPIRED.
      if (!PlanEntitlements.allowsOneMore(limit, counted)) {
        throw new ConflictException(
                ListingErrors.LISTING_LIMIT_REACHED,
                "Your plan allows "
                    + limit
                    + " listing(s) under review, active or paused at a time")
            .withProperty("limit", limit);
      }
    }
    if (renew) {
      property.renew(posterType);
    } else {
      property.submit(posterType);
    }
    property.markSubmitted(clock.instant());
    properties.flush();
    return views.detail(property, true, property.getPostedByUserId());
  }

  public void delete(String callerPublicId, String publicId) {
    Property property = owned(callerId(callerPublicId), publicId);
    property.softDelete(clock.instant());
  }

  /**
   * ACTIVE listings are public; any other status only for the poster or a moderator/admin.
   *
   * @param callerPublicId null for anonymous callers
   */
  @Transactional(readOnly = true)
  public PropertyDetailView get(String callerPublicId, Set<String> callerRoles, String publicId) {
    Property property =
        properties.findByPublicIdAndDeletedAtIsNull(publicId).orElseThrow(ListingService::notFound);
    boolean staff = callerRoles.stream().anyMatch(STAFF_ROLES::contains);
    Long viewer =
        callerPublicId == null ? null : identity.findActiveUserId(callerPublicId).orElse(null);
    boolean poster = viewer != null && property.isPostedBy(viewer);
    if (property.getStatus() != PropertyStatus.ACTIVE && !staff && !poster) {
      throw notFound();
    }
    return views.detail(property, staff || poster, viewer);
  }

  @Transactional(readOnly = true)
  public PageResponse<PropertySummaryView> myListings(
      String callerPublicId, PropertyStatus status, int page, int size) {
    Long userId = callerId(callerPublicId);
    Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
    Page<Property> result =
        status == null
            ? properties.findByPostedByUserIdAndDeletedAtIsNull(userId, pageable)
            : properties.findByPostedByUserIdAndStatusAndDeletedAtIsNull(userId, status, pageable);
    List<PropertySummaryView> items = views.summaries(result.getContent(), userId);
    return new PageResponse<>(
        items,
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  /** A material edit of a live listing re-enters the review queue at the back. */
  private void stampIfSentToReview(Property property, PropertyStatus before) {
    if (before != PropertyStatus.PENDING_REVIEW) {
      property.markSubmitted(clock.instant());
    }
  }

  private record Resolved(ListingContent content, String slug) {}

  /** City/locality, area in sqft and amenities from the input (REQ-002 rules 7 and 8). */
  private Resolved resolve(PropertyInput in) {
    CityRef city =
        location
            .findActiveCityBySlug(in.citySlug())
            .orElseThrow(() ->
                new BusinessRuleException(
                    ListingErrors.CITY_NOT_FOUND, "City " + in.citySlug() + " not found"));
    LocalityRef locality =
        location
            .findActiveLocality(city.id(), in.localitySlug())
            .orElseThrow(() ->
                new BusinessRuleException(
                    ListingErrors.LOCALITY_NOT_FOUND,
                    "Locality " + in.localitySlug() + " not found in " + city.name()));
    var areaSqft = AreaCalculator.toSqft(in.area().value(), in.area().unit(), city);
    Set<Long> amenityIds = amenityIds(in);
    Attributes.requireWithinLimits(in.attributes());
    ListingContent content =
        new ListingContent(
            in.transactionType(),
            in.propertyType(),
            in.title().strip(),
            blankToNull(in.description()),
            city.id(),
            locality.id(),
            blankToNull(in.addressLine()),
            blankToNull(in.landmark()),
            in.pincode(),
            in.latitude(),
            in.longitude(),
            Boolean.TRUE.equals(in.showExactLocation()),
            in.area().value(),
            in.area().unit(),
            areaSqft,
            in.bedrooms(),
            in.bathrooms(),
            in.floorNumber(),
            in.totalFloors(),
            in.furnishing(),
            in.facing(),
            in.possessionStatus(),
            in.availableFrom(),
            in.ownershipType(),
            amenityIds,
            in.attributes());
    return new Resolved(content, Slugs.of(content.title(), locality.name()));
  }

  private Set<Long> amenityIds(PropertyInput in) {
    if (in.amenities() == null || in.amenities().isEmpty()) {
      return Set.of();
    }
    Set<String> codes = new LinkedHashSet<>(in.amenities());
    Map<String, Amenity> found =
        amenities.findByCodeIn(codes).stream()
            .collect(Collectors.toMap(Amenity::getCode, Function.identity()));
    List<String> invalid =
        codes.stream()
            .filter(
                code -> !found.containsKey(code) || !found.get(code).appliesTo(in.propertyType()))
            .toList();
    if (!invalid.isEmpty()) {
      throw new BusinessRuleException(
          ListingErrors.INVALID_AMENITY,
          "Unknown or not applicable to " + in.propertyType() + ": " + String.join(", ", invalid));
    }
    Set<Long> ids = new HashSet<>();
    found.values().forEach(a -> ids.add(a.getId()));
    return ids;
  }

  private static Pricing pricing(PropertyInput in) {
    return new Pricing(
        in.price(),
        Boolean.TRUE.equals(in.priceNegotiable()),
        in.maintenanceMonthly(),
        in.securityDeposit());
  }

  private static PosterType posterTypeOf(UserRef user) {
    return user.hasRole(UserRef.ROLE_BROKER) ? PosterType.BROKER : PosterType.OWNER;
  }

  private static void requireVerifiedIfBroker(UserRef user) {
    if (user.hasRole(UserRef.ROLE_BROKER) && !user.isVerifiedBroker()) {
      throw new ForbiddenException(
          ListingErrors.BROKER_NOT_VERIFIED,
          "Your broker profile must be verified before you can post listings");
    }
  }

  private Property owned(Long userId, String publicId) {
    return properties
        .findByPublicIdAndDeletedAtIsNull(publicId)
        .filter(p -> p.isPostedBy(userId))
        .orElseThrow(ListingService::notFound);
  }

  private Long callerId(String callerPublicId) {
    return identity.findActiveUserId(callerPublicId).orElseThrow(ListingService::unauthorized);
  }

  private UserRef callerRef(String callerPublicId) {
    return identity.findUser(callerId(callerPublicId)).orElseThrow(ListingService::unauthorized);
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }

  private static NotFoundException notFound() {
    return new NotFoundException(ListingErrors.LISTING_NOT_FOUND, "Listing not found");
  }

  private static UnauthorizedException unauthorized() {
    return UnauthorizedException.authenticationRequired();
  }
}
