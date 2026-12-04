package com.propertyhub.listing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.shared.web.ConflictException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** REQ-002 state machine and live-edit rules. */
class PropertyTest {

  static ListingContent content(TransactionType tx) {
    return new ListingContent(
        tx,
        PropertyType.APARTMENT,
        "2 BHK flat in Gomti Nagar",
        "Nice flat",
        1L,
        10L,
        "Vibhuti Khand",
        null,
        "226010",
        new BigDecimal("26.85"),
        new BigDecimal("80.99"),
        false,
        new BigDecimal("1200"),
        AreaUnit.SQFT,
        new BigDecimal("1200"),
        2,
        2,
        3,
        10,
        Furnishing.SEMI_FURNISHED,
        Facing.E,
        PossessionStatus.READY,
        null,
        OwnershipType.FREEHOLD,
        Set.of(5L),
        null);
  }

  static final Pricing PRICING = new Pricing(5_000_000L, false, 2000L, null);

  static Property inStatus(PropertyStatus status, TransactionType tx) {
    Property p = Property.draft(7L, PosterType.OWNER, content(tx), PRICING, "slug");
    switch (status) {
      case DRAFT -> {}
      case PENDING_REVIEW -> p.submit(PosterType.OWNER);
      default -> TestStatus.force(p, status);
    }
    return p;
  }

  static Property active() {
    return inStatus(PropertyStatus.ACTIVE, TransactionType.SALE);
  }

  private static ListingContent with(UnaryOperator<ListingContentBuilder> change) {
    return change.apply(new ListingContentBuilder(content(TransactionType.SALE))).build();
  }

  @Test
  void newListingIsDraftAndSubmitGoesToReviewNeverActive() {
    Property p = Property.draft(7L, PosterType.OWNER, content(TransactionType.SALE), PRICING, "s");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.DRAFT);
    p.submit(PosterType.OWNER);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @Test
  void rejectedCanBeResubmitted() {
    Property p = inStatus(PropertyStatus.REJECTED, TransactionType.SALE);
    p.submit(PosterType.OWNER);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @ParameterizedTest
  @EnumSource(
      value = PropertyStatus.class,
      names = {"DRAFT", "REJECTED"},
      mode = EnumSource.Mode.EXCLUDE)
  void submitFromOtherStatusesIsInvalid(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.SALE);
    assertThatThrownBy(() -> p.submit(PosterType.OWNER))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getCode()).isEqualTo("INVALID_STATUS_TRANSITION"));
  }

  @Test
  void priceOnlyEditKeepsActiveListingLive() {
    Property p = active();
    p.edit(content(TransactionType.SALE), new Pricing(4_500_000L, true, 2500L, 10000L), "slug");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
    assertThat(p.pricing().price()).isEqualTo(4_500_000L);
  }

  @Test
  void equalDecimalsWithDifferentScaleAreNoChange() {
    Property p = active();
    p.edit(with(b -> b.area(new BigDecimal("1200.00"), new BigDecimal("1200.0"))), PRICING, "slug");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
  }

  @ParameterizedTest
  @EnumSource(
      value = Change.class,
      names = {
        "TITLE",
        "DESCRIPTION",
        "PROPERTY_TYPE",
        "TRANSACTION",
        "LOCALITY",
        "ADDRESS",
        "AREA"
      })
  void materialEditSendsActiveListingBackToReview(Change change) {
    Property p = active();
    p.edit(with(change.op), PRICING, "slug");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @Test
  void materialEditOfPausedListingAlsoNeedsReview() {
    Property p = inStatus(PropertyStatus.PAUSED, TransactionType.SALE);
    p.edit(with(Change.TITLE.op), PRICING, "slug");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
  }

  @ParameterizedTest
  @EnumSource(
      value = PropertyStatus.class,
      names = {"DRAFT", "REJECTED", "PENDING_REVIEW"})
  void editOfUnpublishedListingKeepsStatus(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.SALE);
    p.edit(with(Change.TITLE.op), PRICING, "slug");
    assertThat(p.getStatus()).isEqualTo(status);
    assertThat(p.content().title()).isEqualTo("Changed title of listing");
  }

  @ParameterizedTest
  @EnumSource(
      value = PropertyStatus.class,
      names = {"SUSPENDED", "SOLD", "RENTED", "EXPIRED"})
  void closedListingsCannotBeEdited(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.SALE);
    assertThatThrownBy(() -> p.edit(content(TransactionType.SALE), PRICING, "slug"))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getCode()).isEqualTo("LISTING_NOT_EDITABLE"));
    assertThatThrownBy(() -> p.replacePhotos(List.of())).isInstanceOf(ConflictException.class);
  }

  @Test
  void photoChangeOnLiveListingNeedsReviewButSamePhotosDoNot() {
    Property p = inStatus(PropertyStatus.DRAFT, TransactionType.SALE);
    p.replacePhotos(List.of(new PropertyPhoto(1L, 0, true, null)));
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.DRAFT);
    TestStatus.force(p, PropertyStatus.ACTIVE);

    p.replacePhotos(List.of(new PropertyPhoto(1L, 0, true, null)));
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);

    p.replacePhotos(
        List.of(new PropertyPhoto(1L, 0, true, null), new PropertyPhoto(2L, 1, false, "Hall")));
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
    assertThat(p.getPhotos()).extracting(PropertyPhoto::getMediaAssetId).containsExactly(1L, 2L);
  }

  @Test
  void pauseAndResume() {
    Property p = active();
    p.apply(StatusAction.PAUSE);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PAUSED);
    p.apply(StatusAction.RESUME);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
  }

  @ParameterizedTest
  @EnumSource(
      value = PropertyStatus.class,
      names = {"ACTIVE", "PAUSED"})
  void liveSaleCanBeMarkedSoldButNotRented(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.SALE);
    assertThatThrownBy(() -> p.apply(StatusAction.MARK_RENTED))
        .isInstanceOf(ConflictException.class);
    p.apply(StatusAction.MARK_SOLD);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.SOLD);
  }

  @ParameterizedTest
  @EnumSource(
      value = PropertyStatus.class,
      names = {"ACTIVE", "PAUSED"})
  void liveRentalCanBeMarkedRentedButNotSold(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.RENT);
    assertThatThrownBy(() -> p.apply(StatusAction.MARK_SOLD)).isInstanceOf(ConflictException.class);
    p.apply(StatusAction.MARK_RENTED);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.RENTED);
  }

  @ParameterizedTest
  @EnumSource(PropertyStatus.class)
  void everyOtherTransitionIsInvalid(PropertyStatus status) {
    for (StatusAction action : StatusAction.values()) {
      if (action == StatusAction.RENEW) {
        continue; // service path only, see renewIsNotAPlainStatusAction
      }
      Property p = inStatus(status, TransactionType.SALE);
      boolean allowed =
          switch (action) {
            case PAUSE -> status == PropertyStatus.ACTIVE;
            case RESUME -> status == PropertyStatus.PAUSED;
            case MARK_SOLD -> status == PropertyStatus.ACTIVE || status == PropertyStatus.PAUSED;
            case MARK_RENTED -> false;
            case RENEW -> throw new IllegalStateException("skipped");
          };
      if (allowed) {
        p.apply(action);
      } else {
        assertThatThrownBy(() -> p.apply(action))
            .as("%s from %s", action, status)
            .isInstanceOfSatisfying(
                ConflictException.class,
                e -> assertThat(e.getCode()).isEqualTo("INVALID_STATUS_TRANSITION"));
        assertThat(p.getStatus()).isEqualTo(status);
      }
    }
  }

  @ParameterizedTest
  @EnumSource(PropertyStatus.class)
  void renewIsNotAPlainStatusAction(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.SALE);
    assertThatThrownBy(() -> p.apply(StatusAction.RENEW))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(p.getStatus()).isEqualTo(status);
  }

  @Test
  void softDeleteKeepsFirstTimestampAndOwnershipIsByPoster() {
    Property p = active();
    p.softDelete(Instant.parse("2026-12-04T10:00:00Z"));
    p.softDelete(Instant.parse("2026-12-05T10:00:00Z"));
    assertThat(p.getDeletedAt()).isEqualTo(Instant.parse("2026-12-04T10:00:00Z"));
    assertThat(p.isDeleted()).isTrue();
    assertThat(p.isPostedBy(7L)).isTrue();
    assertThat(p.isPostedBy(8L)).isFalse();
  }

  enum Change {
    TITLE(b -> b.title("Changed title of listing")),
    DESCRIPTION(b -> b.description("Other text")),
    PROPERTY_TYPE(b -> b.propertyType(PropertyType.BUILDER_FLOOR)),
    TRANSACTION(b -> b.transactionType(TransactionType.RENT)),
    LOCALITY(b -> b.localityId(11L)),
    ADDRESS(b -> b.addressLine("Gomti Nagar Extension")),
    AREA(b -> b.area(new BigDecimal("1300"), new BigDecimal("1300")));

    final UnaryOperator<ListingContentBuilder> op;

    Change(UnaryOperator<ListingContentBuilder> op) {
      this.op = op;
    }
  }

  @Test
  void reinstateOfLegacySuspensionWithoutStoredStatusGoesLive() {
    // rows suspended before V202612042330 have no status_before_suspension
    Property p = inStatus(PropertyStatus.SUSPENDED, TransactionType.SALE);
    assertThat(p.getStatusBeforeSuspension()).isNull();
    p.reinstate(Instant.now());
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
    assertThat(p.getStatusBeforeSuspension()).isNull();
  }
}
