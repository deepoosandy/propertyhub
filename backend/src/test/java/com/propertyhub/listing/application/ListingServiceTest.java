package com.propertyhub.listing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.listing.domain.Amenity;
import com.propertyhub.listing.domain.AmenityRepository;
import com.propertyhub.listing.domain.AreaUnit;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.Property;
import com.propertyhub.listing.domain.PropertyPhoto;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.StatusAction;
import com.propertyhub.listing.domain.TestStatus;
import com.propertyhub.listing.domain.TransactionType;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocalityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.media.api.MediaApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.api.MediaUrls;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.subscription.api.PlanEntitlements;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class ListingServiceTest {

  private static final String CALLER = "01CALLER0000000000000000AA";
  private static final String LISTING = "01LISTING000000000000000AA";
  private static final long USER_ID = 7L;
  private static final CityRef LUCKNOW =
      new CityRef(1L, "C1", "lucknow", "Lucknow", true, "Uttar Pradesh", null, null);
  private static final LocalityRef GOMTI =
      new LocalityRef(10L, "L1", 1L, "gomti-nagar", "Gomti Nagar", "226010", true);

  private final PropertyRepository properties = mock(PropertyRepository.class);
  private final AmenityRepository amenities = mock(AmenityRepository.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final LocationApi location = mock(LocationApi.class);
  private final MediaApi media = mock(MediaApi.class);
  private final ListingViewAssembler views = mock(ListingViewAssembler.class);
  private final EntitlementApi entitlements = mock(EntitlementApi.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);
  private final ListingService service =
      new ListingService(
          properties, amenities, identity, location, media, views, entitlements, clock);

  @BeforeEach
  void setUp() {
    planLimit(1);
    when(identity.findActiveUserId(CALLER)).thenReturn(Optional.of(USER_ID));
    asUser("USER");
    when(location.findActiveCityBySlug("lucknow")).thenReturn(Optional.of(LUCKNOW));
    when(location.findActiveLocality(1L, "gomti-nagar")).thenReturn(Optional.of(GOMTI));
  }

  /** The caller's effective plan allows {@code maxActiveListings} (null = unlimited). */
  private void planLimit(Integer maxActiveListings) {
    when(entitlements.effectivePlan(USER_ID))
        .thenReturn(
            new PlanEntitlements(
                "TEST",
                PlanEntitlements.Source.FREE,
                null,
                maxActiveListings,
                null,
                null,
                false,
                false,
                false,
                0,
                false));
  }

  private void asUser(String role, String... brokerStatus) {
    Set<String> roles = role.equals("USER") ? Set.of("USER") : Set.of("USER", role);
    when(identity.findUser(USER_ID))
        .thenReturn(
            Optional.of(
                new UserRef(
                    USER_ID,
                    CALLER,
                    "Asha",
                    true,
                    roles,
                    brokerStatus.length == 0 ? null : brokerStatus[0],
                    null)));
  }

  static PropertyInput input(PropertyType type, AreaUnit unit, List<String> amenities) {
    return new PropertyInput(
        TransactionType.SALE,
        type,
        "2 BHK flat near metro",
        null,
        "lucknow",
        "gomti-nagar",
        null,
        null,
        null,
        null,
        null,
        null,
        5_000_000L,
        null,
        null,
        null,
        new AreaInput(new BigDecimal("100"), unit),
        2,
        2,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        amenities,
        null,
        0);
  }

  private static PropertyInput input() {
    return input(PropertyType.APARTMENT, AreaUnit.SQYD, List.of());
  }

  private Property stored(PropertyStatus status, long poster) {
    Property p = Property.draft(poster, PosterType.OWNER, content(), pricing(), "slug");
    TestStatus.force(p, status);
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.of(p));
    return p;
  }

  private static com.propertyhub.listing.domain.ListingContent content() {
    return new com.propertyhub.listing.domain.ListingContent(
        TransactionType.SALE,
        PropertyType.APARTMENT,
        "2 BHK flat near metro",
        null,
        1L,
        10L,
        null,
        null,
        null,
        null,
        null,
        false,
        new BigDecimal("100"),
        AreaUnit.SQYD,
        new BigDecimal("900"),
        2,
        2,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        Set.of(),
        null);
  }

  private static com.propertyhub.listing.domain.Pricing pricing() {
    return new com.propertyhub.listing.domain.Pricing(5_000_000L, false, null, null);
  }

  private static void assertProblem(Runnable call, HttpStatus status, String code) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(status);
              assertThat(e.getCode()).isEqualTo(code);
            });
  }

  // ---- create

  @Test
  void ownerCreatesDraftWithComputedAreaAndSlug() {
    service.create(CALLER, input());

    ArgumentCaptor<Property> saved = ArgumentCaptor.forClass(Property.class);
    verify(properties).saveAndFlush(saved.capture());
    Property p = saved.getValue();
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.DRAFT);
    assertThat(p.getPosterType()).isEqualTo(PosterType.OWNER);
    assertThat(p.getPostedByUserId()).isEqualTo(USER_ID);
    assertThat(p.content().areaSqft()).isEqualByComparingTo("900");
    assertThat(p.content().cityId()).isEqualTo(1L);
    assertThat(p.content().localityId()).isEqualTo(10L);
    assertThat(p.getSlug()).isEqualTo("2-bhk-flat-near-metro-gomti-nagar");
    verify(views).detail(eq(p), eq(true), any());
  }

  @Test
  void unverifiedBrokerCannotCreate() {
    asUser("BROKER", "PENDING");
    assertProblem(
        () -> service.create(CALLER, input()), HttpStatus.FORBIDDEN, "BROKER_NOT_VERIFIED");
    asUser("BROKER");
    assertProblem(
        () -> service.create(CALLER, input()), HttpStatus.FORBIDDEN, "BROKER_NOT_VERIFIED");
    verify(properties, never()).saveAndFlush(any());
  }

  @Test
  void verifiedBrokerCreatesBrokerListing() {
    asUser("BROKER", "VERIFIED");
    service.create(CALLER, input());
    ArgumentCaptor<Property> saved = ArgumentCaptor.forClass(Property.class);
    verify(properties).saveAndFlush(saved.capture());
    assertThat(saved.getValue().getPosterType()).isEqualTo(PosterType.BROKER);
  }

  @Test
  void cityMustBeActiveAndLocalityMustBelongToIt() {
    when(location.findActiveCityBySlug("lucknow")).thenReturn(Optional.empty());
    assertProblem(
        () -> service.create(CALLER, input()), HttpStatus.UNPROCESSABLE_ENTITY, "CITY_NOT_FOUND");

    when(location.findActiveCityBySlug("lucknow")).thenReturn(Optional.of(LUCKNOW));
    when(location.findActiveLocality(1L, "gomti-nagar")).thenReturn(Optional.empty());
    assertProblem(
        () -> service.create(CALLER, input()),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "LOCALITY_NOT_FOUND");
  }

  @Test
  void bighaWithoutCityFactorIsNotSupported() {
    assertProblem(
        () -> service.create(CALLER, input(PropertyType.PLOT, AreaUnit.BIGHA, List.of())),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "AREA_UNIT_NOT_SUPPORTED");
  }

  @Test
  void amenitiesMustExistAndApplyToTheType() {
    when(amenities.findByCodeIn(anyCollection()))
        .thenReturn(
            List.of(
                new Amenity(1L, "LIFT", "Lift", "BUILDING", List.of("APARTMENT")),
                new Amenity(2L, "WIFI", "Wi-Fi", null, null)));

    service.create(CALLER, input(PropertyType.APARTMENT, AreaUnit.SQFT, List.of("LIFT", "WIFI")));
    ArgumentCaptor<Property> saved = ArgumentCaptor.forClass(Property.class);
    verify(properties).saveAndFlush(saved.capture());
    assertThat(saved.getValue().content().amenityIds()).containsExactlyInAnyOrder(1L, 2L);

    assertProblem(
        () -> service.create(CALLER, input(PropertyType.PLOT, AreaUnit.SQFT, List.of("LIFT"))),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "INVALID_AMENITY");
    assertProblem(
        () ->
            service.create(
                CALLER, input(PropertyType.APARTMENT, AreaUnit.SQFT, List.of("HELIPAD"))),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "INVALID_AMENITY");
  }

  // ---- ownership and update

  @Test
  void otherUsersGetNotFoundForEveryPosterAction() {
    stored(PropertyStatus.DRAFT, 99L);
    assertProblem(
        () -> service.update(CALLER, LISTING, input()), HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND");
    assertProblem(() -> service.submit(CALLER, LISTING), HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND");
    assertProblem(
        () ->
            service.changeStatus(
                CALLER, LISTING, com.propertyhub.listing.domain.StatusAction.PAUSE),
        HttpStatus.NOT_FOUND,
        "LISTING_NOT_FOUND");
    assertProblem(() -> service.delete(CALLER, LISTING), HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND");
    assertProblem(
        () -> service.replacePhotos(CALLER, LISTING, List.of()),
        HttpStatus.NOT_FOUND,
        "LISTING_NOT_FOUND");
  }

  @Test
  void updateNeedsCurrentVersion() {
    stored(PropertyStatus.DRAFT, USER_ID);
    PropertyInput noVersion = withVersion(null);
    assertProblem(
        () -> service.update(CALLER, LISTING, noVersion),
        HttpStatus.BAD_REQUEST,
        "VERSION_REQUIRED");
    assertProblem(
        () -> service.update(CALLER, LISTING, withVersion(3)),
        HttpStatus.CONFLICT,
        "VERSION_CONFLICT");
  }

  private static PropertyInput withVersion(Integer version) {
    PropertyInput i = input();
    return new PropertyInput(
        i.transactionType(),
        i.propertyType(),
        i.title(),
        i.description(),
        i.citySlug(),
        i.localitySlug(),
        i.addressLine(),
        i.landmark(),
        i.pincode(),
        i.latitude(),
        i.longitude(),
        i.showExactLocation(),
        i.price(),
        i.priceNegotiable(),
        i.maintenanceMonthly(),
        i.securityDeposit(),
        i.area(),
        i.bedrooms(),
        i.bathrooms(),
        i.floorNumber(),
        i.totalFloors(),
        i.furnishing(),
        i.facing(),
        i.possessionStatus(),
        i.availableFrom(),
        i.ownershipType(),
        i.amenities(),
        i.attributes(),
        version);
  }

  @Test
  void priceOnlyUpdateOfActiveListingStaysActive() {
    Property p = stored(PropertyStatus.ACTIVE, USER_ID);
    PropertyInput i = input();
    PropertyInput cheaper =
        new PropertyInput(
            i.transactionType(),
            i.propertyType(),
            i.title(),
            i.description(),
            i.citySlug(),
            i.localitySlug(),
            i.addressLine(),
            i.landmark(),
            i.pincode(),
            i.latitude(),
            i.longitude(),
            i.showExactLocation(),
            4_000_000L,
            true,
            1500L,
            null,
            i.area(),
            i.bedrooms(),
            i.bathrooms(),
            i.floorNumber(),
            i.totalFloors(),
            i.furnishing(),
            i.facing(),
            i.possessionStatus(),
            i.availableFrom(),
            i.ownershipType(),
            i.amenities(),
            i.attributes(),
            0);
    service.update(CALLER, LISTING, cheaper);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
    assertThat(p.pricing().price()).isEqualTo(4_000_000L);
  }

  // ---- submit

  @Test
  void ownerUnderLimitSubmitsToReview() {
    Property p = stored(PropertyStatus.DRAFT, USER_ID);
    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            eq(USER_ID), anyCollection()))
        .thenReturn(0L);
    service.submit(CALLER, LISTING);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @Test
  void ownerAtLimitCannotSubmit() {
    stored(PropertyStatus.DRAFT, USER_ID);
    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            USER_ID, Property.COUNTED_FOR_LIMIT))
        .thenReturn(1L);
    assertProblem(
        () -> service.submit(CALLER, LISTING), HttpStatus.CONFLICT, "LISTING_LIMIT_REACHED");
  }

  @Test
  void brokerIsLimitedByItsPlanAndTheProblemCarriesTheLimit() {
    Property p = Property.draft(USER_ID, PosterType.BROKER, content(), pricing(), "slug");
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.of(p));
    asUser("BROKER", "VERIFIED");
    planLimit(25);
    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            USER_ID, Property.COUNTED_FOR_LIMIT))
        .thenReturn(25L);
    var ex =
        org.junit.jupiter.api.Assertions.assertThrows(
            ApiException.class, () -> service.submit(CALLER, LISTING));
    assertThat(ex.getCode()).isEqualTo("LISTING_LIMIT_REACHED");
    assertThat(ex.getProperties()).containsEntry("limit", 25);

    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            USER_ID, Property.COUNTED_FOR_LIMIT))
        .thenReturn(24L);
    service.submit(CALLER, LISTING);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @Test
  void brokerMustBeVerifiedToSubmitAndUnlimitedPlanSkipsTheCount() {
    planLimit(null);
    Property p = Property.draft(USER_ID, PosterType.BROKER, content(), pricing(), "slug");
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.of(p));
    asUser("BROKER", "REJECTED");
    assertProblem(
        () -> service.submit(CALLER, LISTING), HttpStatus.FORBIDDEN, "BROKER_NOT_VERIFIED");

    TestStatus.force(p, PropertyStatus.DRAFT);
    asUser("BROKER", "VERIFIED");
    service.submit(CALLER, LISTING);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
    verify(properties, never())
        .countByPostedByUserIdAndStatusInAndDeletedAtIsNull(anyLong(), any());
  }

  @Test
  void formerBrokerIsLimitedLikeAnOwnerAndPosterTypeIsReevaluated() {
    Property p = Property.draft(USER_ID, PosterType.BROKER, content(), pricing(), "slug");
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.of(p));
    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            USER_ID, Property.COUNTED_FOR_LIMIT))
        .thenReturn(1L);
    assertProblem(
        () -> service.submit(CALLER, LISTING), HttpStatus.CONFLICT, "LISTING_LIMIT_REACHED");

    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            USER_ID, Property.COUNTED_FOR_LIMIT))
        .thenReturn(0L);
    service.submit(CALLER, LISTING);
    assertThat(p.getPosterType()).isEqualTo(PosterType.OWNER);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @Test
  void submitLocksThePostersListingsBeforeCounting() {
    stored(PropertyStatus.DRAFT, USER_ID);
    service.submit(CALLER, LISTING);
    var order = org.mockito.Mockito.inOrder(properties);
    order.verify(properties).lockAllOfPoster(USER_ID);
    order
        .verify(properties)
        .countByPostedByUserIdAndStatusInAndDeletedAtIsNull(USER_ID, Property.COUNTED_FOR_LIMIT);
  }

  @Test
  void attributesAreBounded() {
    java.util.Map<String, Object> tooMany = new java.util.HashMap<>();
    for (int i = 0; i < 31; i++) {
      tooMany.put("k" + i, i);
    }
    java.util.Map<String, Object> tooDeep =
        java.util.Map.of(
            "a", java.util.Map.of("b", java.util.Map.of("c", java.util.Map.of("d", 1))));
    java.util.Map<String, Object> tooBig = java.util.Map.of("text", "x".repeat(4100));
    for (var attributes : List.of(tooMany, tooDeep, tooBig)) {
      assertProblem(
          () -> service.create(CALLER, withAttributes(attributes)),
          HttpStatus.BAD_REQUEST,
          "INVALID_ATTRIBUTES");
    }
    service.create(
        CALLER,
        withAttributes(
            java.util.Map.of("roadWidthFt", 30, "corner", true, "sides", List.of("N", "E"))));
    verify(properties).saveAndFlush(any());
  }

  private static PropertyInput withAttributes(java.util.Map<String, Object> attributes) {
    PropertyInput i = input();
    return new PropertyInput(
        i.transactionType(),
        i.propertyType(),
        i.title(),
        i.description(),
        i.citySlug(),
        i.localitySlug(),
        i.addressLine(),
        i.landmark(),
        i.pincode(),
        i.latitude(),
        i.longitude(),
        i.showExactLocation(),
        i.price(),
        i.priceNegotiable(),
        i.maintenanceMonthly(),
        i.securityDeposit(),
        i.area(),
        i.bedrooms(),
        i.bathrooms(),
        i.floorNumber(),
        i.totalFloors(),
        i.furnishing(),
        i.facing(),
        i.possessionStatus(),
        i.availableFrom(),
        i.ownershipType(),
        i.amenities(),
        attributes,
        i.version());
  }

  // ---- renew (REQ-002 rule 6)

  @Test
  void renewOfExpiredListingGoesToReviewAfterLockAndLimit() {
    Property p = stored(PropertyStatus.EXPIRED, USER_ID);
    service.changeStatus(CALLER, LISTING, StatusAction.RENEW);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
    assertThat(p.getSubmittedAt()).isEqualTo(clock.instant());
    var order = org.mockito.Mockito.inOrder(properties);
    order.verify(properties).lockAllOfPoster(USER_ID);
    order
        .verify(properties)
        .countByPostedByUserIdAndStatusInAndDeletedAtIsNull(USER_ID, Property.COUNTED_FOR_LIMIT);
  }

  @Test
  void renewIsBlockedByOwnerLimitAndUnverifiedBroker() {
    Property p = stored(PropertyStatus.EXPIRED, USER_ID);
    when(properties.countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
            USER_ID, Property.COUNTED_FOR_LIMIT))
        .thenReturn(1L);
    assertProblem(
        () -> service.changeStatus(CALLER, LISTING, StatusAction.RENEW),
        HttpStatus.CONFLICT,
        "LISTING_LIMIT_REACHED");
    asUser("BROKER", "PENDING");
    assertProblem(
        () -> service.changeStatus(CALLER, LISTING, StatusAction.RENEW),
        HttpStatus.FORBIDDEN,
        "BROKER_NOT_VERIFIED");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.EXPIRED);
  }

  @Test
  void renewOfNonExpiredListingIsInvalidTransition() {
    stored(PropertyStatus.ACTIVE, USER_ID);
    assertProblem(
        () -> service.changeStatus(CALLER, LISTING, StatusAction.RENEW),
        HttpStatus.CONFLICT,
        "INVALID_STATUS_TRANSITION");
  }

  @Test
  void submitOfLiveListingIsInvalidTransition() {
    stored(PropertyStatus.ACTIVE, USER_ID);
    assertProblem(
        () -> service.submit(CALLER, LISTING), HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION");
  }

  // ---- photos

  private static MediaAssetRef asset(long id, String publicId, long owner) {
    return new MediaAssetRef(id, publicId, owner, new MediaUrls("t", "c", "l"), 800, 600);
  }

  @Test
  void photosMustBeOwnUploadsAndFirstIsCoverByDefault() {
    Property p = stored(PropertyStatus.DRAFT, USER_ID);
    when(media.findByPublicIds(anyCollection()))
        .thenReturn(List.of(asset(1L, "M1", USER_ID), asset(2L, "M2", USER_ID)));
    service.replacePhotos(
        CALLER,
        LISTING,
        List.of(new PhotoInput("M2", null, "Hall"), new PhotoInput("M1", null, null)));
    assertThat(p.getPhotos())
        .extracting(
            PropertyPhoto::getMediaAssetId, PropertyPhoto::getSortOrder, PropertyPhoto::isCover)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(2L, 0, true),
            org.assertj.core.groups.Tuple.tuple(1L, 1, false));

    service.replacePhotos(
        CALLER,
        LISTING,
        List.of(new PhotoInput("M2", false, null), new PhotoInput("M1", true, null)));
    assertThat(p.getPhotos()).extracting(PropertyPhoto::isCover).containsExactly(false, true);
  }

  @Test
  void foreignOrUnknownMediaIsRejected() {
    stored(PropertyStatus.DRAFT, USER_ID);
    when(media.findByPublicIds(anyCollection())).thenReturn(List.of(asset(1L, "M1", 99L)));
    assertProblem(
        () -> service.replacePhotos(CALLER, LISTING, List.of(new PhotoInput("M1", null, null))),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "MEDIA_NOT_OWNED");
    assertProblem(
        () -> service.replacePhotos(CALLER, LISTING, List.of(new PhotoInput("M9", null, null))),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "MEDIA_NOT_OWNED");
  }

  @Test
  void duplicateMediaAndSeveralCoversAreBadRequests() {
    stored(PropertyStatus.DRAFT, USER_ID);
    assertProblem(
        () ->
            service.replacePhotos(
                CALLER,
                LISTING,
                List.of(new PhotoInput("M1", null, null), new PhotoInput("M1", null, null))),
        HttpStatus.BAD_REQUEST,
        "DUPLICATE_MEDIA");
    assertProblem(
        () ->
            service.replacePhotos(
                CALLER,
                LISTING,
                List.of(new PhotoInput("M1", true, null), new PhotoInput("M2", true, null))),
        HttpStatus.BAD_REQUEST,
        "MULTIPLE_COVERS");
  }

  @Test
  void newPhotosOnActiveListingSendItToReview() {
    Property p = stored(PropertyStatus.ACTIVE, USER_ID);
    when(media.findByPublicIds(anyCollection())).thenReturn(List.of(asset(1L, "M1", USER_ID)));
    service.replacePhotos(CALLER, LISTING, List.of(new PhotoInput("M1", null, null)));
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  // ---- visibility and delete

  @Test
  void activeListingIsPublicOtherStatusesOnlyForPosterAndStaff() {
    Property p = stored(PropertyStatus.ACTIVE, 99L);
    service.get(null, Set.of(), LISTING);
    verify(views).detail(p, false, null);

    TestStatus.force(p, PropertyStatus.PENDING_REVIEW);
    assertProblem(
        () -> service.get(null, Set.of(), LISTING), HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND");
    assertProblem(
        () -> service.get(CALLER, Set.of("USER"), LISTING),
        HttpStatus.NOT_FOUND,
        "LISTING_NOT_FOUND");

    service.get(CALLER, Set.of("MODERATOR"), LISTING);
    verify(views).detail(eq(p), eq(true), any());
  }

  @Test
  void posterSeesOwnDraft() {
    Property p = stored(PropertyStatus.DRAFT, USER_ID);
    service.get(CALLER, Set.of("USER"), LISTING);
    verify(views).detail(eq(p), eq(true), any());
  }

  @Test
  void deletedListingIsNotFound() {
    when(properties.findByPublicIdAndDeletedAtIsNull(LISTING)).thenReturn(Optional.empty());
    assertProblem(
        () -> service.get(CALLER, Set.of("ADMIN"), LISTING),
        HttpStatus.NOT_FOUND,
        "LISTING_NOT_FOUND");
  }

  @Test
  void posterSoftDeletes() {
    Property p = stored(PropertyStatus.ACTIVE, USER_ID);
    service.delete(CALLER, LISTING);
    assertThat(p.getDeletedAt()).isEqualTo(clock.instant());
  }

  @Test
  void unknownCallerIsUnauthorized() {
    when(identity.findActiveUserId(CALLER)).thenReturn(Optional.empty());
    assertProblem(() -> service.create(CALLER, input()), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
    verify(views, never()).detail(any(), anyBoolean(), any());
  }
}
