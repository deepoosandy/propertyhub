package com.propertyhub.listing.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.listing.api.ListingSummaryViews.AreaView;
import com.propertyhub.listing.api.ListingSummaryViews.CityView;
import com.propertyhub.listing.api.ListingSummaryViews.LocalityView;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ListingViews.AmenityView;
import com.propertyhub.listing.application.ListingViews.ImageView;
import com.propertyhub.listing.application.ListingViews.PosterView;
import com.propertyhub.listing.application.ListingViews.PropertyDetailView;
import com.propertyhub.listing.application.ListingViews.UrlsView;
import com.propertyhub.listing.domain.Amenity;
import com.propertyhub.listing.domain.AmenityRepository;
import com.propertyhub.listing.domain.ListingContent;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.Pricing;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyPhoto;
import com.propertyhub.listing.domain.ShortlistRepository;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocalityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.media.api.MediaApi;
import com.propertyhub.media.api.MediaAssetRef;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Maps listings to contract views, batching lookups into other modules' facades. */
@Component
class ListingViewAssembler {

  private final AmenityRepository amenities;
  private final LocationApi location;
  private final MediaApi media;
  private final IdentityApi identity;
  private final ShortlistRepository shortlists;
  private final Clock clock;

  ListingViewAssembler(
      AmenityRepository amenities,
      LocationApi location,
      MediaApi media,
      IdentityApi identity,
      ShortlistRepository shortlists,
      Clock clock) {
    this.clock = clock;
    this.amenities = amenities;
    this.location = location;
    this.media = media;
    this.identity = identity;
    this.shortlists = shortlists;
  }

  /**
   * @param fullDetails poster/moderator view; otherwise the exact address and coordinates are
   *     hidden unless the poster chose to show them
   * @param viewerUserId authenticated caller (sets {@code isShortlisted}); null when anonymous
   */
  PropertyDetailView detail(Property p, boolean fullDetails, Long viewerUserId) {
    ListingContent c = p.content();
    Pricing pricing = p.pricing();
    CityRef city = first(location.findCitiesByIds(List.of(c.cityId())));
    LocalityRef locality =
        c.localityId() == null
            ? null
            : first(location.findLocalitiesByIds(List.of(c.localityId())));
    List<Amenity> amenityList =
        c.amenityIds().isEmpty()
            ? List.of()
            : amenities.findByIdIn(c.amenityIds()).stream()
                .sorted(Comparator.comparing(Amenity::getCode))
                .toList();
    List<PropertyPhoto> photos = p.getPhotos();
    Map<Long, MediaAssetRef> assets =
        assets(photos.stream().map(PropertyPhoto::getMediaAssetId).toList());
    List<ImageView> images =
        photos.stream()
            .filter(ph -> assets.containsKey(ph.getMediaAssetId()))
            .map(ph -> image(ph, assets.get(ph.getMediaAssetId())))
            .toList();
    UserRef poster = identity.findUser(p.getPostedByUserId()).orElse(null);
    boolean showLocation = fullDetails || c.showExactLocation();

    PropertyInput details =
        new PropertyInput(
            c.transactionType(),
            c.propertyType(),
            c.title(),
            c.description(),
            city == null ? null : city.slug(),
            locality == null ? null : locality.slug(),
            showLocation ? c.addressLine() : null,
            c.landmark(),
            c.pincode(),
            showLocation ? c.latitude() : null,
            showLocation ? c.longitude() : null,
            c.showExactLocation(),
            pricing.price(),
            pricing.priceNegotiable(),
            pricing.maintenanceMonthly(),
            pricing.securityDeposit(),
            new AreaInput(c.areaValue(), c.areaUnit()),
            c.bedrooms(),
            c.bathrooms(),
            c.floorNumber(),
            c.totalFloors(),
            c.furnishing(),
            c.facing(),
            c.possessionStatus(),
            c.availableFrom(),
            c.ownershipType(),
            amenityList.stream().map(Amenity::getCode).toList(),
            c.attributes(),
            p.getVersion());

    // One clock read, so isFeatured and featuredUntil always agree.
    Instant now = clock.instant();
    return new PropertyDetailView(
        p.getPublicId(),
        p.getSlug(),
        c.title(),
        c.transactionType(),
        c.propertyType(),
        p.getStatus(),
        pricing.price(),
        area(c),
        c.bedrooms(),
        cityView(city),
        localityView(locality),
        coverUrl(photos, assets),
        p.getPosterType(),
        p.isFeaturedAt(now),
        p.isFeaturedAt(now) ? p.getFeaturedUntil() : null,
        p.getPublishedAt(),
        c.description(),
        images,
        amenityList.stream()
            .map(a -> new AmenityView(a.getCode(), a.getLabel(), a.getCategory()))
            .toList(),
        details,
        posterView(p.getPosterType(), poster),
        fullDetails ? p.getRejectionReasonCode() : null,
        fullDetails ? p.getRejectionNote() : null,
        p.getExpiresAt(),
        p.getVersion(),
        viewerUserId == null
            ? null
            : shortlists.existsByUserIdAndPropertyId(viewerUserId, p.getId()));
  }

  /** Staff views: no {@code isShortlisted}. */
  List<PropertySummaryView> summaries(List<Property> list) {
    return summaries(list, null);
  }

  /**
   * Scalar columns only (no amenity collection); photos are batch-fetched for the cover. With a
   * viewer, one query marks the listings they shortlisted.
   */
  List<PropertySummaryView> summaries(List<Property> list, Long viewerUserId) {
    Set<Long> saved =
        viewerUserId == null || list.isEmpty()
            ? Set.of()
            : Set.copyOf(
                shortlists.findShortlisted(
                    viewerUserId, list.stream().map(Property::getId).toList()));
    Map<Long, CityRef> cities =
        location.findCitiesByIds(distinct(list, Property::getCityId)).stream()
            .collect(Collectors.toMap(CityRef::id, Function.identity()));
    Map<Long, LocalityRef> localities =
        location.findLocalitiesByIds(distinct(list, Property::getLocalityId)).stream()
            .collect(Collectors.toMap(LocalityRef::id, Function.identity()));
    Map<Long, MediaAssetRef> covers =
        assets(
            list.stream()
                .map(p -> cover(p.getPhotos()))
                .filter(Objects::nonNull)
                .map(PropertyPhoto::getMediaAssetId)
                .distinct()
                .toList());
    // One clock read for the whole page, so isFeatured and featuredUntil always agree.
    Instant now = clock.instant();
    return list.stream()
        .map(p ->
            new PropertySummaryView(
                p.getPublicId(),
                p.getSlug(),
                p.getTitle(),
                p.getTransactionType().name(),
                p.getPropertyType().name(),
                p.getStatus().name(),
                p.getPrice(),
                new AreaView(p.getAreaValue(), p.getAreaUnit().name(), p.getAreaSqft()),
                p.getBedrooms(),
                cityView(cities.get(p.getCityId())),
                localityView(p.getLocalityId() == null ? null : localities.get(p.getLocalityId())),
                coverUrl(p.getPhotos(), covers),
                p.getPosterType().name(),
                p.isFeaturedAt(now),
                p.isFeaturedAt(now) ? p.getFeaturedUntil() : null,
                p.getPublishedAt(),
                p.getVersion(),
                viewerUserId == null ? null : saved.contains(p.getId())))
        .toList();
  }

  private static AreaView area(ListingContent c) {
    return new AreaView(c.areaValue(), c.areaUnit().name(), c.areaSqft());
  }

  private static CityView cityView(CityRef c) {
    return c == null ? null : new CityView(c.publicId(), c.name(), c.slug(), c.stateName());
  }

  private static LocalityView localityView(LocalityRef l) {
    return l == null ? null : new LocalityView(l.publicId(), l.name(), l.slug(), l.pincode());
  }

  private static ImageView image(PropertyPhoto ph, MediaAssetRef a) {
    return new ImageView(
        a.publicId(),
        new UrlsView(a.urls().thumb(), a.urls().card(), a.urls().large()),
        a.width(),
        a.height(),
        ph.isCover(),
        ph.getCaption());
  }

  private static PosterView posterView(PosterType type, UserRef user) {
    if (user == null) {
      return new PosterView(null, type, null, null);
    }
    boolean broker = type == PosterType.BROKER;
    return new PosterView(
        user.fullName(),
        type,
        broker ? user.isVerifiedBroker() : null,
        broker ? user.agencyName() : null);
  }

  private static PropertyPhoto cover(List<PropertyPhoto> photos) {
    return photos.stream()
        .filter(PropertyPhoto::isCover)
        .findFirst()
        .orElse(photos.isEmpty() ? null : photos.get(0));
  }

  private static String coverUrl(List<PropertyPhoto> photos, Map<Long, MediaAssetRef> assets) {
    PropertyPhoto cover = cover(photos);
    MediaAssetRef asset = cover == null ? null : assets.get(cover.getMediaAssetId());
    return asset == null ? null : asset.urls().card();
  }

  private Map<Long, MediaAssetRef> assets(List<Long> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return media.findByIds(ids).stream()
        .collect(Collectors.toMap(MediaAssetRef::id, Function.identity()));
  }

  private static List<Long> distinct(List<Property> list, Function<Property, Long> id) {
    return list.stream().map(id).filter(Objects::nonNull).distinct().toList();
  }

  private static <T> T first(List<T> list) {
    return list.isEmpty() ? null : list.get(0);
  }
}
