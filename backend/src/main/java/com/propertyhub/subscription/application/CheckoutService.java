package com.propertyhub.subscription.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.security.RateLimiter;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.BusinessRuleException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.shared.web.ValidationFailedException;
import com.propertyhub.subscription.api.FeaturedListingPort;
import com.propertyhub.subscription.api.FeaturedListingPort.FeatureTarget;
import com.propertyhub.subscription.application.PlanViews.CheckoutView;
import com.propertyhub.subscription.application.PlanViews.PaymentResultView;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PaymentRepository;
import com.propertyhub.subscription.domain.PaymentStatus;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanCodes;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.PlanPricing;
import com.propertyhub.subscription.domain.PlanRepository;
import com.propertyhub.subscription.domain.PlanSnapshot;
import com.propertyhub.subscription.domain.Subscription;
import com.propertyhub.subscription.domain.SubscriptionErrors;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.subscription.domain.SubscriptionStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Buying plans and add-ons (REQ-005 r7, r8; ADR-011): checkout creates a pending purchase and a
 * Razorpay order; the purchase is switched on only by a verified signal (the Checkout result here,
 * or the webhook). The gateway call runs outside any transaction.
 */
@Service
public class CheckoutService {

  private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);
  private static final Set<Integer> BILLING_MONTHS = Set.of(1, 3, 12);

  /** Contract CheckoutRequest. */
  public record CheckoutCommand(String planCode, Integer billingMonths, String propertyId) {}

  /** Contract CheckoutConfirmation. */
  public record Confirmation(
      String razorpayPaymentId, String razorpayOrderId, String razorpaySignature) {}

  /**
   * A priced purchase before anything is stored; {@code upgrade}: a higher-priced plan than the
   * paid plan running now.
   */
  record Quote(
      long planId,
      PlanSnapshot snapshot,
      Integer billingMonths,
      Long propertyId,
      long creditPaise,
      long duePaise,
      boolean upgrade) {}

  /** The quote and, when nothing was due, what the immediate activation did. */
  private record Prepared(Quote quote, ActivationService.Outcome outcome) {}

  private final IdentityApi identity;
  private final PlanRepository plans;
  private final SubscriptionRepository subscriptions;
  private final PaymentRepository payments;
  private final EntitlementService entitlements;
  private final ActivationService activation;
  private final FeaturedListingPort listings;
  private final PaymentGatewayPort gateway;
  private final PlanService planService;
  private final RateLimiter rateLimiter;
  private final UserLock userLock;
  private final SubscriptionProperties props;
  private final TransactionTemplate tx;
  private final TransactionTemplate readTx;
  private final Clock clock;

  public CheckoutService(
      IdentityApi identity,
      PlanRepository plans,
      SubscriptionRepository subscriptions,
      PaymentRepository payments,
      EntitlementService entitlements,
      ActivationService activation,
      FeaturedListingPort listings,
      PaymentGatewayPort gateway,
      PlanService planService,
      RateLimiter rateLimiter,
      UserLock userLock,
      SubscriptionProperties props,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.rateLimiter = rateLimiter;
    this.userLock = userLock;
    this.props = props;
    this.identity = identity;
    this.plans = plans;
    this.subscriptions = subscriptions;
    this.payments = payments;
    this.entitlements = entitlements;
    this.activation = activation;
    this.listings = listings;
    this.gateway = gateway;
    this.planService = planService;
    this.tx = new TransactionTemplate(transactionManager);
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setReadOnly(true);
    this.clock = clock;
  }

  public CheckoutView checkout(CurrentUser caller, CheckoutCommand command) {
    long userId = userId(caller);
    RateLimiter.Decision allowed =
        rateLimiter.tryAcquire("subscription-checkout:" + userId, props.checkoutRateLimit());
    if (!allowed.allowed()) {
      throw new TooManyRequestsException(
          "RATE_LIMITED", "Too many checkouts, retry later", allowed.retryAfterSeconds());
    }
    Prepared prepared =
        tx.execute(s -> {
          Instant now = clock.instant();
          // Serialises with activations of this user (same lock as ActivationService.settle).
          userLock.lock(userId);
          List<Subscription> locked = subscriptions.lockAllOfUser(userId);
          Quote q = quote(userId, command, now);
          if (q.upgrade()) {
            cancelOtherPlanCheckouts(locked);
          }
          if (q.duePaise() > 0) {
            return new Prepared(q, null);
          }
          Subscription purchase = subscriptions.save(pending(userId, q));
          return new Prepared(q, activation.activateWithoutPayment(purchase, locked, now));
        });
    Quote q = prepared.quote();
    PlanSnapshot plan = q.snapshot();
    if (prepared.outcome() != null) {
      log.info(
          "event=checkout_activated_without_payment plan={} creditPaise={} bonusDays={}",
          plan.code(),
          q.creditPaise(),
          prepared.outcome().bonusDays());
      return new CheckoutView(
          "ACTIVATED",
          plan.code(),
          q.billingMonths(),
          0,
          q.creditPaise(),
          prepared.outcome().bonusDays(),
          Payment.CURRENCY_INR,
          null,
          null,
          null,
          null);
    }
    Payment payment = Payment.draft(userId, q.duePaise(), q.creditPaise());
    String orderId = gateway.createOrder(q.duePaise(), Payment.CURRENCY_INR, payment.getPublicId());
    tx.executeWithoutResult(s -> {
      Subscription purchase = subscriptions.save(pending(userId, q));
      payments.save(payment.attach(purchase.getId(), orderId));
    });
    log.info(
        "event=checkout_created paymentId={} plan={} amountPaise={} creditPaise={}",
        payment.getPublicId(),
        plan.code(),
        q.duePaise(),
        q.creditPaise());
    return new CheckoutView(
        "PAYMENT_REQUIRED",
        plan.code(),
        q.billingMonths(),
        q.duePaise(),
        q.creditPaise(),
        0,
        Payment.CURRENCY_INR,
        payment.getPublicId(),
        Payment.GATEWAY_RAZORPAY,
        orderId,
        gateway.keyId());
  }

  /**
   * Verifies the Razorpay Checkout result and activates the purchase; repeat calls change nothing.
   * Returns the payment's outcome and the caller's effective plan.
   */
  public PaymentResultView confirm(CurrentUser caller, String paymentId, Confirmation c) {
    long userId = userId(caller);
    withOwnPayment(
        userId,
        paymentId,
        payment -> {
          if (!payment.getGatewayOrderId().equals(c.razorpayOrderId())
              || !gateway.isValidPaymentSignature(
                  payment.getGatewayOrderId(), c.razorpayPaymentId(), c.razorpaySignature())) {
            log.warn("event=payment_signature_invalid paymentId={} via=confirm", paymentId);
            throw new BadRequestException(
                SubscriptionErrors.PAYMENT_SIGNATURE_INVALID, "The payment could not be verified");
          }
          activation.settle(payment, c.razorpayPaymentId(), clock.instant());
        });
    return paymentResult(userId, paymentId);
  }

  /** The caller's own payment (read-only, e.g. the web polling for a webhook-settled payment). */
  public PaymentResultView payment(CurrentUser caller, String paymentId) {
    return paymentResult(userId(caller), paymentId);
  }

  /** Contract PaymentResult of the user's own payment; someone else's or unknown: 404. */
  PaymentResultView paymentResult(long userId, String paymentId) {
    record Found(String status, String planCode) {}
    Found found =
        readTx.execute(s -> {
          Payment p =
              payments
                  .findByPublicId(paymentId)
                  .filter(x -> x.getUserId() == userId)
                  .orElseThrow(() ->
                      new NotFoundException(
                          SubscriptionErrors.PAYMENT_NOT_FOUND, "Payment not found"));
          String planCode =
              subscriptions
                  .findById(p.getSubscriptionId())
                  .map(sub -> sub.snapshot().code())
                  .orElse(null);
          return new Found(apiStatus(p.getStatus()), planCode);
        });
    return new PaymentResultView(
        paymentId, found.status(), found.planCode(), planService.subscriptionOf(userId));
  }

  /** Contract PaymentResult.paymentStatus: CREATED is PENDING to clients. */
  static String apiStatus(PaymentStatus status) {
    return status == PaymentStatus.CREATED ? "PENDING" : status.name();
  }

  /**
   * Runs {@code action} on the caller's own payment in one transaction, holding the user lock and
   * then the payment row lock (same order as checkout, the webhook and the lifecycle job). A lost
   * deadlock or lock wait reruns the whole transaction (at most {@link LockRetry#ATTEMPTS} tries).
   * Someone else's or an unknown payment: 404.
   */
  void withOwnPayment(long userId, String paymentId, Consumer<Payment> action) {
    LockRetry.run(
        "payment_settle",
        () -> {
          tx.executeWithoutResult(s -> {
            if (!payments.findUserIdByPublicId(paymentId).map(id -> id == userId).orElse(false)) {
              throw new NotFoundException(
                  SubscriptionErrors.PAYMENT_NOT_FOUND, "Payment not found");
            }
            userLock.lock(userId);
            Payment payment =
                payments
                    .lockByPublicId(paymentId)
                    .filter(p -> p.getUserId() == userId)
                    .orElseThrow(() ->
                        new NotFoundException(
                            SubscriptionErrors.PAYMENT_NOT_FOUND, "Payment not found"));
            action.accept(payment);
          });
          return null;
        });
  }

  Quote quote(long userId, CheckoutCommand command, Instant now) {
    Plan plan =
        plans
            .findByCode(command.planCode())
            .filter(Plan::isActive)
            .orElseThrow(
                () -> new NotFoundException(SubscriptionErrors.PLAN_NOT_FOUND, "Plan not found"));
    if (plan.getPricePaise() <= 0) {
      throw new BusinessRuleException(
          SubscriptionErrors.PLAN_NOT_PURCHASABLE, "Free plans cannot be bought");
    }
    if (!EntitlementService.audienceFits(
        plan.getAudience(), entitlements.isVerifiedBroker(userId))) {
      throw new ForbiddenException(
          SubscriptionErrors.PLAN_NOT_AVAILABLE, "This plan is not available to you");
    }
    boolean isPlan = plan.getKind() == PlanKind.PLAN;
    Integer months = command.billingMonths();
    if (isPlan && (months == null || !BILLING_MONTHS.contains(months))) {
      throw new ValidationFailedException(
          "billingMonths", "BILLING_MONTHS", "billingMonths must be 1, 3 or 12 for a plan");
    }
    if (!isPlan && months != null) {
      throw new ValidationFailedException(
          "billingMonths", "BILLING_MONTHS", "billingMonths is not allowed for an add-on");
    }
    boolean featured = PlanCodes.OWNER_FEATURED.equals(plan.getCode());
    Long propertyId = null;
    if (featured) {
      if (command.propertyId() == null || command.propertyId().isBlank()) {
        throw new ValidationFailedException(
            "propertyId", "PROPERTY_ID", "propertyId is required for a featured boost");
      }
      propertyId = target(userId, command.propertyId()).id();
    } else if (command.propertyId() != null) {
      throw new ValidationFailedException(
          "propertyId", "PROPERTY_ID", "propertyId is only allowed for a featured boost");
    }

    long price;
    int periodDays;
    long credit = 0;
    boolean upgrade = false;
    if (isPlan) {
      price =
          PlanPricing.price(
              plan.getPricePaise(),
              months,
              plan.getQuarterlyDiscountPct(),
              plan.getYearlyDiscountPct());
      periodDays = Math.multiplyExact(months, plan.getDurationDays());
      PlanSnapshot probe = PlanSnapshot.of(plan, price, periodDays);
      List<Subscription> chain =
          ActivationService.chain(
              subscriptions.findRunning(userId, EntitlementService.RUNNING, now), null, now);
      Subscription current = ActivationService.current(chain, now);
      upgrade = current != null && ActivationService.isUpgrade(probe, current);
      credit = PlanPricing.credit(ActivationService.creditablePeriods(probe, chain, now), now);
    } else {
      price = plan.getPricePaise();
      periodDays = plan.getDurationDays();
    }
    return new Quote(
        plan.getId(),
        PlanSnapshot.of(plan, price, periodDays),
        isPlan ? months : null,
        propertyId,
        Math.min(credit, price),
        PlanPricing.due(price, credit),
        upgrade);
  }

  /**
   * A new upgrade checkout replaces the user's other unpaid plan checkouts (REQ-005 r8, decision
   * B), so one plan's credit is not quoted to several open orders. A payment that still arrives for
   * one of them is settled by the credit rule at activation.
   */
  private void cancelOtherPlanCheckouts(List<Subscription> locked) {
    List<Long> replaced = new ArrayList<>();
    for (Subscription s : locked) {
      if (s.getStatus() == SubscriptionStatus.PENDING_PAYMENT
          && s.getPlan().getKind() == PlanKind.PLAN) {
        s.cancelPending();
        replaced.add(s.getId());
      }
    }
    if (!replaced.isEmpty()) {
      payments.failCreated(
          replaced, PaymentStatus.CREATED, PaymentStatus.FAILED, Payment.CHECKOUT_REPLACED);
      log.info("event=checkout_replaced count={}", replaced.size());
    }
  }

  /** The caller's own ACTIVE listing, else 404 / 409. */
  FeatureTarget target(long userId, String propertyPublicId) {
    FeatureTarget target =
        listings
            .findOwnListing(userId, propertyPublicId)
            .orElseThrow(() ->
                new NotFoundException(SubscriptionErrors.LISTING_NOT_FOUND, "Listing not found"));
    if (!target.active()) {
      throw new ConflictException(
          SubscriptionErrors.LISTING_NOT_ACTIVE, "Only an active listing can be featured");
    }
    return target;
  }

  private Subscription pending(long userId, Quote q) {
    return Subscription.pending(
        userId,
        plans.getReferenceById(q.planId()),
        q.snapshot(),
        q.billingMonths(),
        q.propertyId());
  }

  long userId(CurrentUser caller) {
    return identity
        .findActiveUserId(caller.publicId())
        .orElseThrow(UnauthorizedException::authenticationRequired);
  }
}
