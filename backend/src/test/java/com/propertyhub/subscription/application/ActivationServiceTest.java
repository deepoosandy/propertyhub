package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.subscription.api.FeaturedListingPort;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PaymentStatus;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanAudience;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.PlanPricing;
import com.propertyhub.subscription.domain.PlanSnapshot;
import com.propertyhub.subscription.domain.Subscription;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.subscription.domain.SubscriptionStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

class ActivationServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
  private static final Duration MONTH = Duration.ofDays(30);

  private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
  private final FeaturedListingPort listings = mock(FeaturedListingPort.class);
  private final NotificationApi notifications = mock(NotificationApi.class);
  private long ids = 1000;
  private final ActivationService service =
      new ActivationService(subscriptions, listings, notifications, mock(UserLock.class));
  private final List<Subscription> rows = new ArrayList<>();

  static Plan plan(String code, PlanKind kind, long price, int days) {
    Plan p = BeanUtils.instantiateClass(Plan.class);
    ReflectionTestUtils.setField(p, "code", code);
    ReflectionTestUtils.setField(p, "kind", kind);
    ReflectionTestUtils.setField(
        p, "audience", code.startsWith("OWNER") ? PlanAudience.OWNER : PlanAudience.BROKER);
    ReflectionTestUtils.setField(p, "pricePaise", price);
    ReflectionTestUtils.setField(p, "durationDays", days);
    ReflectionTestUtils.setField(p, "maxActiveListings", 1);
    return p;
  }

  static final Plan PRO = plan("BROKER_PRO", PlanKind.PLAN, 99_900, 30);
  static final Plan BUSINESS = plan("BROKER_BUSINESS", PlanKind.PLAN, 249_900, 30);
  static final Plan EXTRA = plan("OWNER_EXTRA_LISTING", PlanKind.ADD_ON, 29_900, 90);
  static final Plan FEATURED = plan("OWNER_FEATURED", PlanKind.ADD_ON, 19_900, 15);

  private Subscription pending(Plan plan, int months, Long propertyId) {
    int days =
        plan.getKind() == PlanKind.PLAN ? months * plan.getDurationDays() : plan.getDurationDays();
    Subscription s =
        Subscription.pending(
            7L,
            plan,
            PlanSnapshot.of(plan, plan.getPricePaise() * Math.max(1, months), days),
            plan.getKind() == PlanKind.PLAN ? months : null,
            propertyId);
    rows.add(s);
    when(subscriptions.lockAllOfUser(7L)).thenReturn(List.copyOf(rows));
    return s;
  }

  /** Settles a payment of {@code amount} for the purchase. */
  private Payment pay(Subscription s, long amount) {
    return pay(s, amount, NOW);
  }

  private Payment pay(Subscription s, long amount, Instant at) {
    long id = ++ids;
    ReflectionTestUtils.setField(s, "id", id);
    when(subscriptions.findById(id)).thenReturn(Optional.of(s));
    Payment p = Payment.draft(7L, amount, 0).attach(id, "order_" + id);
    service.settle(p, "pay_" + id, at);
    return p;
  }

  /** Pays exactly the price less the credit owed now. */
  private Payment payDue(Subscription s) {
    long credit =
        PlanPricing.credit(
            ActivationService.creditablePeriods(
                s.snapshot(), ActivationService.chain(rows, s, NOW), NOW),
            NOW);
    return pay(s, s.snapshot().totalPaise() - credit);
  }

  private Subscription running(Plan plan, Instant start, Instant end) {
    Subscription s = pending(plan, 1, null);
    s.activate(start, end, NOW);
    return s;
  }

  @Test
  void firstPlanStartsNow() {
    Subscription s = pending(PRO, 3, null);
    payDue(s);
    assertThat(s.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    assertThat(s.getStartsAt()).isEqualTo(NOW);
    assertThat(s.getEndsAt()).isEqualTo(NOW.plus(Duration.ofDays(90)));
  }

  @Test
  void samePlanExtendsFromTheCurrentEndAndPushesLaterPlansBack() {
    Subscription current =
        running(BUSINESS, NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(20)));
    Subscription lower = running(PRO, current.getEndsAt(), current.getEndsAt().plus(MONTH));
    assertThat(lower.getStatus()).isEqualTo(SubscriptionStatus.SCHEDULED);
    Subscription again = pending(BUSINESS, 1, null);
    payDue(again);
    assertThat(again.getStatus()).isEqualTo(SubscriptionStatus.SCHEDULED);
    assertThat(again.getStartsAt()).isEqualTo(current.getEndsAt());
    assertThat(again.getEndsAt()).isEqualTo(current.getEndsAt().plus(MONTH));
    assertThat(lower.getStartsAt()).isEqualTo(again.getEndsAt());
    assertThat(lower.getEndsAt()).isEqualTo(again.getEndsAt().plus(MONTH));
    assertThat(current.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
  }

  @Test
  void higherPlanStartsNowAndSupersedesTheCurrentOneAndItsExtensions() {
    Subscription current =
        running(PRO, NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(20)));
    Subscription extension = running(PRO, current.getEndsAt(), current.getEndsAt().plus(MONTH));
    List<PlanPricing.PaidPeriod> credit =
        ActivationService.creditablePeriods(
            PlanSnapshot.of(BUSINESS, 249_900, 30), ActivationService.chain(rows, null, NOW), NOW);
    assertThat(credit).hasSize(2);
    Subscription up = pending(BUSINESS, 1, null);
    payDue(up);
    assertThat(up.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    assertThat(up.getStartsAt()).isEqualTo(NOW);
    assertThat(up.getEndsAt()).isEqualTo(NOW.plus(MONTH));
    assertThat(current.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
    assertThat(current.getEndsAt()).isEqualTo(NOW);
    assertThat(extension.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
  }

  @Test
  void lowerPlanIsScheduledFromTheEndOfTheCurrentPlan() {
    Subscription current =
        running(BUSINESS, NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(20)));
    Subscription down = pending(PRO, 12, null);
    payDue(down);
    assertThat(down.getStatus()).isEqualTo(SubscriptionStatus.SCHEDULED);
    assertThat(down.getStartsAt()).isEqualTo(current.getEndsAt());
    assertThat(down.getEndsAt()).isEqualTo(current.getEndsAt().plus(Duration.ofDays(360)));
    assertThat(ActivationService.creditablePeriods(down.snapshot(), List.of(current), NOW))
        .isEmpty();
  }

  @Test
  void extraListingRunsForItsDurationFromNow() {
    Subscription s = pending(EXTRA, 0, null);
    payDue(s);
    assertThat(s.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    assertThat(s.getEndsAt()).isEqualTo(NOW.plus(Duration.ofDays(90)));
  }

  @Test
  void featuredBoostFeaturesTheListing() {
    when(listings.feature(
            anyLong(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
        .thenReturn(Optional.of(NOW.plus(Duration.ofDays(15))));
    Subscription s = pending(FEATURED, 0, 42L);
    payDue(s);
    verify(listings).feature(42L, Duration.ofDays(15), NOW);
    assertThat(s.getEndsAt()).isEqualTo(NOW.plus(Duration.ofDays(15)));
  }

  @Test
  void settleIsIdempotentAndActivatesOnlyPendingPurchases() {
    Subscription s = pending(PRO, 1, null);
    ReflectionTestUtils.setField(s, "id", 99L);
    when(subscriptions.findById(99L)).thenReturn(Optional.of(s));
    Payment payment = Payment.draft(7L, 99_900, 0).attach(99L, "order_1");
    assertThat(service.settle(payment, "pay_1", NOW)).isTrue();
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
    assertThat(payment.getGatewayPaymentId()).isEqualTo("pay_1");
    Instant end = s.getEndsAt();
    assertThat(service.settle(payment, "pay_2", NOW.plusSeconds(5))).isFalse();
    assertThat(payment.getGatewayPaymentId()).isEqualTo("pay_1");
    // a second payment for an already active purchase applies nothing: refund it
    assertThat(pay(s, 99_900).getStatus()).isEqualTo(PaymentStatus.REFUND_DUE);
    assertThat(s.getEndsAt()).isEqualTo(end);
  }

  @Test
  void failedPaymentCanStillBePaidByALaterAttempt() {
    Payment payment = Payment.draft(7L, 99_900, 0).attach(99L, "order_1");
    payment.markFailed("pay_x", "BAD_REQUEST_ERROR");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    payment.markPaid("pay_y", NOW);
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
    payment.markFailed("pay_z", "LATE");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
  }

  @Test
  void paymentNoLongerCoveredByTheCreditIsRefundDueAndActivatesNothing() {
    Subscription current =
        running(PRO, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)));
    Subscription a = pending(BUSINESS, 1, null);
    Subscription b = pending(BUSINESS, 1, null);
    // both quoted 249900 - 96500 = 153400; the first one consumes the Pro credit
    Payment first = pay(a, 153_400);
    assertThat(first.getStatus()).isEqualTo(PaymentStatus.PAID);
    assertThat(first.getCreditPaise()).isEqualTo(96_500);
    assertThat(current.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
    Payment second = pay(b, 153_400);
    assertThat(second.getStatus()).isEqualTo(PaymentStatus.REFUND_DUE);
    assertThat(second.getFailureReason()).isEqualTo("REFUND_DUE");
    assertThat(b.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
    assertThat(b.getStartsAt()).isNull();
    verify(notifications)
        .enqueue(
            org.mockito.ArgumentMatchers.argThat(
                r -> r.templateCode().equals("PAYMENT_REFUND_DUE") && r.userId() == 7L));
  }

  @Test
  void creditBeyondThePriceBecomesBonusDays() {
    // 12 months of Pro: 959000 for 360 days, 359 whole days unused -> 956300
    Plan pro12 = plan("BROKER_PRO", PlanKind.PLAN, 99_900, 30);
    Subscription year =
        Subscription.pending(7L, pro12, PlanSnapshot.of(pro12, 959_000, 360), 12, null);
    rows.add(year);
    year.activate(
        NOW.minus(Duration.ofHours(1)),
        NOW.plus(Duration.ofDays(360)).minus(Duration.ofHours(1)),
        NOW);
    Subscription up = pending(BUSINESS, 1, null);
    ActivationService.Outcome o = service.activateWithoutPayment(up, List.copyOf(rows), NOW);
    // (956300 - 249900) x 30 / 249900 = 84.8 -> 84 days
    assertThat(o.bonusDays()).isEqualTo(84);
    assertThat(o.creditAppliedPaise()).isEqualTo(249_900);
    assertThat(up.getEndsAt()).isEqualTo(NOW.plus(Duration.ofDays(114)));
    assertThat(up.snapshot().periodDays()).isEqualTo(114);
    assertThat(year.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
  }

  @Test
  void aDayBoundaryOfTheOldPlanBetweenCheckoutAndPaymentIsForgiven() {
    Subscription current =
        running(PRO, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)));
    Subscription up = pending(BUSINESS, 1, null);
    // quoted at NOW: 29 days -> 96500, due 153400; paid an hour later: 28 days -> 93200
    Payment p = pay(up, 153_400, NOW.plus(Duration.ofHours(1)));
    assertThat(p.getStatus()).isEqualTo(PaymentStatus.PAID);
    assertThat(p.getCreditPaise()).isEqualTo(93_200);
    assertThat(up.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    assertThat(up.getEndsAt()).isEqualTo(NOW.plus(Duration.ofHours(1)).plus(MONTH));
    assertThat(current.getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
    // a second checkout quoted on the same credit: now consumed, beyond the tolerance
    Subscription again = pending(BUSINESS, 1, null);
    assertThat(pay(again, 153_400, NOW.plus(Duration.ofHours(2))).getStatus())
        .isEqualTo(PaymentStatus.REFUND_DUE);
  }

  @Test
  void toleranceIsOneDayOfEachSupersededPeriodPlusTheRounding() {
    assertThat(PlanPricing.creditTolerance(List.of())).isEqualTo(100);
    assertThat(
            PlanPricing.creditTolerance(
                List.of(new PlanPricing.PaidPeriod(99_900, 30, NOW, NOW.plus(MONTH)))))
        .isEqualTo(3_430);
  }
}
