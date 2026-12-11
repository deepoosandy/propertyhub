package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.security.InMemoryRateLimiter;
import com.propertyhub.shared.security.RateLimiter;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.subscription.api.FeaturedListingPort;
import com.propertyhub.subscription.api.FeaturedListingPort.FeatureTarget;
import com.propertyhub.subscription.application.CheckoutService.CheckoutCommand;
import com.propertyhub.subscription.application.CheckoutService.Confirmation;
import com.propertyhub.subscription.application.PlanViews.CheckoutView;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PaymentRepository;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.PlanRepository;
import com.propertyhub.subscription.domain.PlanSnapshot;
import com.propertyhub.subscription.domain.Subscription;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

class CheckoutServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
  private static final CurrentUser CALLER = new CurrentUser("01CALLER", Set.of("USER"));

  private final IdentityApi identity = mock(IdentityApi.class);
  private final PlanRepository plans = mock(PlanRepository.class);
  private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
  private final PaymentRepository payments = mock(PaymentRepository.class);
  private final EntitlementService entitlements = mock(EntitlementService.class);
  private final ActivationService activation = mock(ActivationService.class);
  private final FeaturedListingPort listings = mock(FeaturedListingPort.class);
  private final PaymentGatewayPort gateway = mock(PaymentGatewayPort.class);
  private final PlanService planService = mock(PlanService.class);
  private final RateLimiter rateLimiter = new InMemoryRateLimiter(Clock.fixed(NOW, ZoneOffset.UTC));

  private final CheckoutService service =
      new CheckoutService(
          identity,
          plans,
          subscriptions,
          payments,
          entitlements,
          activation,
          listings,
          gateway,
          planService,
          rateLimiter,
          mock(UserLock.class),
          new SubscriptionProperties(""),
          mock(PlatformTransactionManager.class),
          Clock.fixed(NOW, ZoneOffset.UTC));

  private Plan plan(String code, PlanKind kind, long price, int days) {
    Plan p = ActivationServiceTest.plan(code, kind, price, days);
    ReflectionTestUtils.setField(p, "id", (long) code.hashCode());
    ReflectionTestUtils.setField(p, "active", true);
    ReflectionTestUtils.setField(p, "quarterlyDiscountPct", 10);
    ReflectionTestUtils.setField(p, "yearlyDiscountPct", 20);
    when(plans.findByCode(code)).thenReturn(Optional.of(p));
    when(plans.getReferenceById(p.getId())).thenReturn(p);
    return p;
  }

  private Plan pro;
  private Plan business;

  @BeforeEach
  void setUp() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.of(7L));
    pro = plan("BROKER_PRO", PlanKind.PLAN, 99_900, 30);
    business = plan("BROKER_BUSINESS", PlanKind.PLAN, 249_900, 30);
    plan("OWNER_FREE", PlanKind.PLAN, 0, 90);
    plan("OWNER_EXTRA_LISTING", PlanKind.ADD_ON, 29_900, 90);
    plan("OWNER_FEATURED", PlanKind.ADD_ON, 19_900, 15);
    when(activation.activateWithoutPayment(any(), any(), any()))
        .thenReturn(new ActivationService.Outcome(true, 5, 0));
    when(subscriptions.save(any()))
        .thenAnswer(i -> {
          Subscription saved = i.getArgument(0);
          ReflectionTestUtils.setField(saved, "id", 55L);
          return saved;
        });
    when(gateway.createOrder(anyLong(), anyString(), anyString()))
        .thenAnswer(i -> "order_" + i.getArgument(2));
    when(gateway.keyId()).thenReturn("rzp_test_key");
  }

  private void broker(boolean verified) {
    when(entitlements.isVerifiedBroker(7L)).thenReturn(verified);
  }

  private static String code(Runnable call) {
    try {
      call.run();
    } catch (ApiException e) {
      return e.getCode();
    }
    return null;
  }

  @Test
  void audienceAndKindRules() {
    broker(false);
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null))))
        .isEqualTo("PLAN_NOT_AVAILABLE");
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("OWNER_FREE", 1, null))))
        .isEqualTo("PLAN_NOT_PURCHASABLE");
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("NOPE", 1, null))))
        .isEqualTo("PLAN_NOT_FOUND");
    assertThat(
            code(() ->
                service.checkout(CALLER, new CheckoutCommand("OWNER_EXTRA_LISTING", 1, null))))
        .isEqualTo("VALIDATION_FAILED");
    assertThat(
            code(() ->
                service.checkout(CALLER, new CheckoutCommand("OWNER_EXTRA_LISTING", null, "01X"))))
        .isEqualTo("VALIDATION_FAILED");
    assertThat(
            code(() -> service.checkout(CALLER, new CheckoutCommand("OWNER_FEATURED", null, null))))
        .isEqualTo("VALIDATION_FAILED");
    broker(true);
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 6, null))))
        .isEqualTo("VALIDATION_FAILED");
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", null, null))))
        .isEqualTo("VALIDATION_FAILED");
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, "01X"))))
        .isEqualTo("VALIDATION_FAILED");
    assertThat(
            code(() ->
                service.checkout(CALLER, new CheckoutCommand("OWNER_EXTRA_LISTING", null, null))))
        .isEqualTo("PLAN_NOT_AVAILABLE");
    verify(gateway, never()).createOrder(anyLong(), anyString(), anyString());
  }

  @Test
  void featuredTargetMustBeMyActiveListing() {
    broker(false);
    when(listings.findOwnListing(7L, "01GONE")).thenReturn(Optional.empty());
    when(listings.findOwnListing(7L, "01PAUSED"))
        .thenReturn(Optional.of(new FeatureTarget(5L, "01PAUSED", false, null)));
    assertThat(
            code(() ->
                service.checkout(CALLER, new CheckoutCommand("OWNER_FEATURED", null, "01GONE"))))
        .isEqualTo("LISTING_NOT_FOUND");
    assertThat(
            code(() ->
                service.checkout(CALLER, new CheckoutCommand("OWNER_FEATURED", null, "01PAUSED"))))
        .isEqualTo("LISTING_NOT_ACTIVE");
  }

  @Test
  void quarterlyPlanCreatesAPendingPurchaseAndAnOrder() {
    broker(true);
    CheckoutView view = service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 3, null));
    assertThat(view.result()).isEqualTo("PAYMENT_REQUIRED");
    assertThat(view.amountPaise()).isEqualTo(269_700);
    assertThat(view.creditPaise()).isZero();
    assertThat(view.gatewayOrderId()).isEqualTo("order_" + view.paymentId());
    assertThat(view.gatewayKey()).isEqualTo("rzp_test_key");
    assertThat(view.billingMonths()).isEqualTo(3);
    ArgumentCaptor<Payment> payment = ArgumentCaptor.forClass(Payment.class);
    verify(payments).save(payment.capture());
    assertThat(payment.getValue().getAmountPaise()).isEqualTo(269_700);
    assertThat(payment.getValue().getPublicId()).isEqualTo(view.paymentId());
    ArgumentCaptor<Subscription> sub = ArgumentCaptor.forClass(Subscription.class);
    verify(subscriptions).save(sub.capture());
    assertThat(sub.getValue().snapshot().totalPaise()).isEqualTo(269_700);
    assertThat(sub.getValue().snapshot().periodDays()).isEqualTo(90);
    verify(activation, never()).activateWithoutPayment(any(), any(), any());
  }

  @Test
  void upgradeCreditsTheUnusedDaysOfTheCurrentPaidPlan() {
    broker(true);
    Subscription current = Subscription.pending(7L, pro, PlanSnapshot.of(pro, 99_900, 30), 1, null);
    current.activate(NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)), NOW);
    when(subscriptions.findRunning(eq(7L), any(), eq(NOW))).thenReturn(List.of(current));
    CheckoutView view = service.checkout(CALLER, new CheckoutCommand("BROKER_BUSINESS", 1, null));
    assertThat(view.creditPaise()).isEqualTo(96_500);
    assertThat(view.amountPaise()).isEqualTo(153_400);
    // buying the same plan again or a lower one has no credit
    assertThat(service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null)).creditPaise())
        .isZero();
  }

  @Test
  void nothingDueActivatesAtOnceWithoutAPayment() {
    broker(true);
    Subscription current =
        Subscription.pending(7L, business, PlanSnapshot.of(business, 2_998_800, 360), 12, null);
    current.activate(NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(359)), NOW);
    ReflectionTestUtils.setField(pro, "pricePaise", 300_000L); // admin made Pro dearer
    when(subscriptions.findRunning(eq(7L), any(), eq(NOW))).thenReturn(List.of(current));
    CheckoutView view = service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null));
    assertThat(view.result()).isEqualTo("ACTIVATED");
    assertThat(view.amountPaise()).isZero();
    assertThat(view.creditPaise()).isEqualTo(300_000);
    assertThat(view.paymentId()).isNull();
    assertThat(view.bonusDays()).isEqualTo(5);
    verify(activation).activateWithoutPayment(any(), any(), eq(NOW));
    verify(gateway, never()).createOrder(anyLong(), anyString(), anyString());
    verify(payments, never()).save(any());
  }

  @Test
  void confirmNeedsMyPaymentAndAValidSignature() {
    Payment mine = Payment.draft(7L, 99_900, 0).attach(1L, "order_1");
    Payment theirs = Payment.draft(8L, 99_900, 0).attach(2L, "order_2");
    when(payments.findUserIdByPublicId("P1")).thenReturn(Optional.of(7L));
    when(payments.findUserIdByPublicId("P2")).thenReturn(Optional.of(8L));
    when(payments.lockByPublicId("P1")).thenReturn(Optional.of(mine));
    when(payments.lockByPublicId("P2")).thenReturn(Optional.of(theirs));
    when(gateway.isValidPaymentSignature("order_1", "pay_1", "good")).thenReturn(true);
    assertThat(
            code(() -> service.confirm(CALLER, "P2", new Confirmation("pay_1", "order_2", "good"))))
        .isEqualTo("PAYMENT_NOT_FOUND");
    assertThat(
            code(() -> service.confirm(CALLER, "P1", new Confirmation("pay_1", "order_1", "bad"))))
        .isEqualTo("PAYMENT_SIGNATURE_INVALID");
    assertThat(
            code(() -> service.confirm(CALLER, "P1", new Confirmation("pay_1", "order_9", "good"))))
        .isEqualTo("PAYMENT_SIGNATURE_INVALID");
    verify(activation, never()).settle(any(), any(), any());
    when(payments.findByPublicId("P1")).thenReturn(Optional.of(mine));
    var result = service.confirm(CALLER, "P1", new Confirmation("pay_1", "order_1", "good"));
    verify(activation).settle(mine, "pay_1", NOW);
    verify(planService).subscriptionOf(7L);
    assertThat(result.paymentId()).isEqualTo("P1");
    assertThat(result.paymentStatus()).isEqualTo("PENDING"); // the mock settle changed nothing
  }

  @Test
  void paymentPollShowsMyPaymentsStatusOnly() {
    Payment mine = Payment.draft(7L, 99_900, 0).attach(55L, "order_1");
    Payment theirs = Payment.draft(8L, 99_900, 0).attach(56L, "order_2");
    when(payments.findByPublicId("P1")).thenReturn(Optional.of(mine));
    when(payments.findByPublicId("P2")).thenReturn(Optional.of(theirs));
    Subscription sub = Subscription.pending(7L, pro, PlanSnapshot.of(pro, 99_900, 30), 1, null);
    when(subscriptions.findById(55L)).thenReturn(Optional.of(sub));
    assertThat(code(() -> service.payment(CALLER, "P2"))).isEqualTo("PAYMENT_NOT_FOUND");
    assertThat(code(() -> service.payment(CALLER, "P9"))).isEqualTo("PAYMENT_NOT_FOUND");
    var result = service.payment(CALLER, "P1");
    assertThat(result.paymentStatus()).isEqualTo("PENDING");
    assertThat(result.planCode()).isEqualTo("BROKER_PRO");
    mine.markPaid("pay_1", NOW);
    assertThat(service.payment(CALLER, "P1").paymentStatus()).isEqualTo("PAID");
    mine.markRefundDue("pay_1", NOW);
    assertThat(service.payment(CALLER, "P1").paymentStatus()).isEqualTo("REFUND_DUE");
    Payment failed = Payment.draft(7L, 99_900, 0).attach(55L, "order_3");
    failed.markFailed("pay_x", "BAD_REQUEST_ERROR");
    when(payments.findByPublicId("P3")).thenReturn(Optional.of(failed));
    assertThat(service.payment(CALLER, "P3").paymentStatus()).isEqualTo("FAILED");
  }

  @Test
  void confirmRetriesTheTransactionAfterALostDeadlock() {
    Payment mine = Payment.draft(7L, 99_900, 0).attach(1L, "order_1");
    when(payments.findUserIdByPublicId("P1")).thenReturn(Optional.of(7L));
    when(payments.lockByPublicId("P1"))
        .thenThrow(new org.springframework.dao.CannotAcquireLockException("deadlock"))
        .thenReturn(Optional.of(mine));
    when(gateway.isValidPaymentSignature("order_1", "pay_1", "good")).thenReturn(true);
    when(payments.findByPublicId("P1")).thenReturn(Optional.of(mine));
    service.confirm(CALLER, "P1", new Confirmation("pay_1", "order_1", "good"));
    verify(payments, org.mockito.Mockito.times(2)).lockByPublicId("P1");
    verify(activation).settle(mine, "pay_1", NOW);
  }

  @Test
  void confirmGivesUpAfterThreeLostLockRaces() {
    when(payments.findUserIdByPublicId("P1")).thenReturn(Optional.of(7L));
    when(payments.lockByPublicId("P1"))
        .thenThrow(new org.springframework.dao.CannotAcquireLockException("lock wait timeout"));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> service.confirm(CALLER, "P1", new Confirmation("pay_1", "order_1", "good")))
        .isInstanceOf(org.springframework.dao.CannotAcquireLockException.class);
    verify(payments, org.mockito.Mockito.times(LockRetry.ATTEMPTS)).lockByPublicId("P1");
    verify(activation, never()).settle(any(), any(), any());
  }

  @Test
  void gatewayFailureStoresNothing() {
    broker(true);
    when(gateway.createOrder(anyLong(), anyString(), anyString()))
        .thenThrow(new com.propertyhub.subscription.domain.PaymentGatewayException("down"));
    assertThatThrownBy(() -> service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null)))
        .isInstanceOf(ApiException.class);
    verify(subscriptions, never()).save(any());
    verify(payments, never()).save(any());
  }

  @Test
  void checkoutsAreRateLimitedPerUser() {
    broker(true);
    for (int i = 0; i < 20; i++) {
      service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null));
    }
    assertThat(code(() -> service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null))))
        .isEqualTo("RATE_LIMITED");
  }

  @Test
  void anUpgradeCheckoutReplacesTheOtherUnpaidPlanCheckouts() {
    broker(true);
    Subscription current = Subscription.pending(7L, pro, PlanSnapshot.of(pro, 99_900, 30), 1, null);
    current.activate(NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)), NOW);
    Subscription open =
        Subscription.pending(7L, business, PlanSnapshot.of(business, 249_900, 30), 1, null);
    ReflectionTestUtils.setField(open, "id", 77L);
    when(subscriptions.lockAllOfUser(7L)).thenReturn(List.of(current, open));
    when(subscriptions.findRunning(eq(7L), any(), eq(NOW))).thenReturn(List.of(current));
    service.checkout(CALLER, new CheckoutCommand("BROKER_PRO", 1, null)); // same plan: no upgrade
    assertThat(open.getStatus())
        .isEqualTo(com.propertyhub.subscription.domain.SubscriptionStatus.PENDING_PAYMENT);
    service.checkout(CALLER, new CheckoutCommand("BROKER_BUSINESS", 1, null));
    assertThat(open.getStatus())
        .isEqualTo(com.propertyhub.subscription.domain.SubscriptionStatus.CANCELLED);
    verify(payments)
        .failCreated(
            List.of(77L),
            com.propertyhub.subscription.domain.PaymentStatus.CREATED,
            com.propertyhub.subscription.domain.PaymentStatus.FAILED,
            "CHECKOUT_REPLACED");
  }
}
