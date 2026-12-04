package com.propertyhub.listing.domain;

import static com.propertyhub.listing.domain.PropertyTest.inStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.shared.web.ConflictException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Moderator decisions, renew and review stamping on the listing state machine (REQ-002). */
class PropertyModerationTest {

  private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

  private static Property pending() {
    return inStatus(PropertyStatus.PENDING_REVIEW, TransactionType.SALE);
  }

  private static void assertInvalid(Property p, Consumer<Property> action) {
    PropertyStatus before = p.getStatus();
    assertThatThrownBy(() -> action.accept(p))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getCode()).isEqualTo("INVALID_STATUS_TRANSITION"));
    assertThat(p.getStatus()).isEqualTo(before);
  }

  @Test
  void approvePublishesWithCityExpiry() {
    Property p = pending();
    p.approve(NOW, 90);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
    assertThat(p.getPublishedAt()).isEqualTo(NOW);
    assertThat(p.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(90)));
  }

  @Test
  void approveWithoutCityExpiryNeverExpires() {
    Property p = pending();
    p.approve(NOW, null);
    assertThat(p.getExpiresAt()).isNull();
  }

  @Test
  void rejectStoresReasonUntilResubmit() {
    Property p = pending();
    p.reject("POOR_PHOTOS", "Blurry");
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.REJECTED);
    assertThat(p.getRejectionReasonCode()).isEqualTo("POOR_PHOTOS");
    assertThat(p.getRejectionNote()).isEqualTo("Blurry");
    p.submit(PosterType.OWNER);
    assertThat(p.getRejectionReasonCode()).isNull();
    assertThat(p.getRejectionNote()).isNull();
  }

  @ParameterizedTest
  @EnumSource(
      value = PropertyStatus.class,
      names = "PENDING_REVIEW",
      mode = EnumSource.Mode.EXCLUDE)
  void approveAndRejectOnlyFromPendingReview(PropertyStatus status) {
    assertInvalid(inStatus(status, TransactionType.SALE), p -> p.approve(NOW, 90));
    assertInvalid(inStatus(status, TransactionType.SALE), p -> p.reject("OTHER", null));
  }

  @ParameterizedTest
  @EnumSource(PropertyStatus.class)
  void suspendOnlyFromLiveStatuses(PropertyStatus status) {
    Property p = inStatus(status, TransactionType.SALE);
    if (Set.of(PropertyStatus.ACTIVE, PropertyStatus.PAUSED).contains(status)) {
      p.suspend();
      assertThat(p.getStatus()).isEqualTo(PropertyStatus.SUSPENDED);
    } else {
      assertInvalid(p, Property::suspend);
    }
  }

  @Test
  void reinstateReturnsToActiveWhileValidElseExpired() {
    Property valid = pending();
    valid.approve(NOW, 90);
    valid.suspend();
    valid.reinstate(NOW.plus(Duration.ofDays(10)));
    assertThat(valid.getStatus()).isEqualTo(PropertyStatus.ACTIVE);

    Property lapsed = pending();
    lapsed.approve(NOW, 90);
    lapsed.suspend();
    lapsed.reinstate(NOW.plus(Duration.ofDays(91)));
    assertThat(lapsed.getStatus()).isEqualTo(PropertyStatus.EXPIRED);

    Property noExpiry = pending();
    noExpiry.approve(NOW, null);
    noExpiry.suspend();
    noExpiry.reinstate(NOW.plus(Duration.ofDays(1000)));
    assertThat(noExpiry.getStatus()).isEqualTo(PropertyStatus.ACTIVE);
  }

  @Test
  void reinstateRestoresPausedAndExpiresEitherWhenLapsed() {
    Property paused = pending();
    paused.approve(NOW, 90);
    paused.apply(StatusAction.PAUSE);
    paused.suspend();
    assertThat(paused.getStatusBeforeSuspension()).isEqualTo(PropertyStatus.PAUSED);
    paused.reinstate(NOW.plus(Duration.ofDays(1)));
    assertThat(paused.getStatus()).isEqualTo(PropertyStatus.PAUSED);
    assertThat(paused.getStatusBeforeSuspension()).isNull();

    Property lapsedPaused = pending();
    lapsedPaused.approve(NOW, 90);
    lapsedPaused.apply(StatusAction.PAUSE);
    lapsedPaused.suspend();
    lapsedPaused.reinstate(NOW.plus(Duration.ofDays(91)));
    assertThat(lapsedPaused.getStatus()).isEqualTo(PropertyStatus.EXPIRED);
    assertThat(lapsedPaused.getStatusBeforeSuspension()).isNull();
  }

  @ParameterizedTest
  @EnumSource(value = PropertyStatus.class, names = "SUSPENDED", mode = EnumSource.Mode.EXCLUDE)
  void reinstateOnlyFromSuspended(PropertyStatus status) {
    assertInvalid(inStatus(status, TransactionType.SALE), p -> p.reinstate(NOW));
  }

  @Test
  void renewExpiredGoesToReviewAndReapprovalStartsNewPeriod() {
    Property p = pending();
    p.approve(NOW, 90);
    TestStatus.force(p, PropertyStatus.EXPIRED);
    p.renew(PosterType.OWNER);
    assertThat(p.getStatus()).isEqualTo(PropertyStatus.PENDING_REVIEW);
    Instant later = NOW.plus(Duration.ofDays(100));
    p.markSubmitted(later);
    assertThat(p.getSubmittedAt()).isEqualTo(later);
    p.approve(later, 90);
    assertThat(p.getExpiresAt()).isEqualTo(later.plus(Duration.ofDays(90)));
  }

  @ParameterizedTest
  @EnumSource(value = PropertyStatus.class, names = "EXPIRED", mode = EnumSource.Mode.EXCLUDE)
  void renewOnlyFromExpired(PropertyStatus status) {
    assertInvalid(inStatus(status, TransactionType.SALE), p -> p.renew(PosterType.OWNER));
  }

  @Test
  void markSubmittedOnlyStampsListingsInReview() {
    for (PropertyStatus status : EnumSet.allOf(PropertyStatus.class)) {
      Property p = inStatus(status, TransactionType.SALE);
      p.markSubmitted(NOW);
      assertThat(p.getSubmittedAt())
          .as(status.name())
          .isEqualTo(status == PropertyStatus.PENDING_REVIEW ? NOW : null);
    }
  }
}
