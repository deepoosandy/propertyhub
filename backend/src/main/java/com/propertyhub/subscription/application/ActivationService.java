package com.propertyhub.subscription.application;

import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTemplates;
import com.propertyhub.subscription.api.FeaturedListingPort;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PlanCodes;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.PlanPricing;
import com.propertyhub.subscription.domain.PlanPricing.PaidPeriod;
import com.propertyhub.subscription.domain.PlanSnapshot;
import com.propertyhub.subscription.domain.Subscription;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.subscription.domain.SubscriptionStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Switches a paid purchase on (REQ-005 r7, r8). Callers lock the payment row first; this then locks
 * all purchase rows of the user, so two activations of one user never interleave.
 *
 * <p>A user's paid PLANs form a chain: the one running now, then SCHEDULED ones back to back. The
 * same plan again is inserted right after the running one (and its earlier extensions), pushing
 * later ones back; a higher-priced plan starts now and supersedes the running one and its
 * extensions (their unused days were credited at checkout); a lower-priced one is appended at the
 * end. Add-ons start now: an extra listing slot for its duration, a featured boost on its listing.
 * Upgrade credit is decided at activation (decision A); credit beyond the price becomes bonus days
 * (decision C).
 */
@Service
class ActivationService {

  private static final Logger log = LoggerFactory.getLogger(ActivationService.class);

  private final SubscriptionRepository subscriptions;
  private final FeaturedListingPort listings;
  private final NotificationApi notifications;
  private final UserLock userLock;

  ActivationService(
      SubscriptionRepository subscriptions,
      FeaturedListingPort listings,
      NotificationApi notifications,
      UserLock userLock) {
    this.userLock = userLock;
    this.subscriptions = subscriptions;
    this.listings = listings;
    this.notifications = notifications;
  }

  /**
   * What an activation did: {@code bonusDays} from credit beyond the price (decision C), {@code
   * creditAppliedPaise} the upgrade credit consumed (at most the price).
   */
  record Outcome(boolean activated, int bonusDays, long creditAppliedPaise) {
    static final Outcome NOT_APPLIED = new Outcome(false, 0, 0);
  }

  /**
   * Settles a locked payment once (later calls change nothing). The upgrade credit is decided now,
   * under the user lock (REQ-005 r8, decision A): if what was paid plus the credit owed now covers
   * the price, the purchase is activated; otherwise nothing is activated, the payment is REFUND_DUE
   * (the admin refunds it) and the user is told in-app.
   *
   * @return true when this call settled it
   */
  @Transactional(propagation = Propagation.MANDATORY)
  boolean settle(Payment payment, String gatewayPaymentId, Instant now) {
    if (payment.isSettled()) {
      return false;
    }
    Subscription purchase =
        subscriptions
            .findById(payment.getSubscriptionId())
            .orElseThrow(() -> new IllegalStateException("payment without purchase"));
    userLock.lock(purchase.getUserId()); // re-entrant: callers already hold it
    List<Subscription> all = subscriptions.lockAllOfUser(purchase.getUserId());
    if (!purchase.awaitsActivation()) {
      // Already switched on (cannot happen with one payment per purchase): money taken, nothing to
      // apply, so it is refunded rather than silently kept.
      refundDue(payment, purchase, gatewayPaymentId, now);
      return true;
    }
    Outcome outcome = apply(purchase, all, payment.getAmountPaise(), now);
    if (outcome.activated()) {
      payment.markPaid(gatewayPaymentId, now, outcome.creditAppliedPaise());
      log.info(
          "event=payment_paid paymentId={} subscriptionId={} amountPaise={} creditPaise={}"
              + " bonusDays={}",
          payment.getPublicId(),
          purchase.getPublicId(),
          payment.getAmountPaise(),
          outcome.creditAppliedPaise(),
          outcome.bonusDays());
    } else {
      refundDue(payment, purchase, gatewayPaymentId, now);
    }
    return true;
  }

  private void refundDue(
      Payment payment, Subscription purchase, String gatewayPaymentId, Instant now) {
    payment.markRefundDue(gatewayPaymentId, now);
    purchase.cancelPending();
    PlanSnapshot plan = purchase.snapshot();
    notifications.enqueue(
        NotificationRequest.inApp(
            purchase.getUserId(),
            NotificationTemplates.PAYMENT_REFUND_DUE,
            Map.of("planName", plan.name() != null ? plan.name() : plan.code()),
            null));
    log.warn("event=payment_refund_due paymentId={}", payment.getPublicId());
  }

  /**
   * Activates a purchase that costs nothing after credit (checkout); the caller already holds the
   * user lock ({@link SubscriptionRepository#lockAllOfUser}).
   */
  @Transactional(propagation = Propagation.MANDATORY)
  Outcome activateWithoutPayment(Subscription purchase, List<Subscription> locked, Instant now) {
    return apply(purchase, locked, 0, now);
  }

  private Outcome apply(
      Subscription purchase, List<Subscription> all, long amountPaid, Instant now) {
    PlanSnapshot bought = purchase.snapshot();
    Outcome outcome = new Outcome(true, 0, 0);
    if (purchase.getPlan().getKind() == PlanKind.PLAN) {
      List<Subscription> chain = chain(all, purchase, now);
      long price = bought.totalPaise();
      List<PaidPeriod> superseded = creditablePeriods(bought, chain, now);
      long credit = PlanPricing.credit(superseded, now);
      // A day boundary of the old plan may pass between checkout and payment: up to one day of
      // its value plus the rupee rounding is forgiven; a bigger gap (credit used elsewhere) is not.
      if (amountPaid + credit + PlanPricing.creditTolerance(superseded) < price) {
        return Outcome.NOT_APPLIED;
      }
      int bonus =
          PlanPricing.bonusDays(
              Math.max(0, amountPaid + credit - price), price, bought.periodDays());
      if (bonus > 0) {
        purchase.addBonus(bonus, PlanPricing.valueOfDays(bonus, price, bought.periodDays()));
      }
      Duration length = Duration.ofDays(purchase.snapshot().periodDays());
      activatePlan(purchase, chain, length, now);
      outcome = new Outcome(true, bonus, Math.min(credit, price));
    } else {
      Duration length = Duration.ofDays(bought.periodDays());
      if (PlanCodes.OWNER_FEATURED.equals(bought.code())
          && listings.feature(purchase.getPropertyId(), length, now).isEmpty()) {
        // Deleted since checkout: the purchase is still honoured as paid (refunds are manual).
        log.warn("event=featured_boost_target_missing subscriptionId={}", purchase.getPublicId());
      }
      purchase.activate(now, now.plus(length), now);
    }
    log.info(
        "event=subscription_activated subscriptionId={} plan={} status={} startsAt={} endsAt={}",
        purchase.getPublicId(),
        bought.code(),
        purchase.getStatus(),
        purchase.getStartsAt(),
        purchase.getEndsAt());
    return outcome;
  }

  private static void activatePlan(
      Subscription purchase, List<Subscription> chain, Duration length, Instant now) {
    Subscription current = current(chain, now);
    if (current == null) {
      purchase.activate(now, now.plus(length), now);
      rechain(chain, purchase.getEndsAt(), now);
      return;
    }
    String code = purchase.snapshot().code();
    List<Subscription> extensions = extensionsOf(current, chain);
    List<Subscription> rest = new ArrayList<>(chain);
    rest.removeAll(extensions);
    if (code.equals(current.snapshot().code())) {
      Instant start = extensions.getLast().getEndsAt();
      purchase.activate(start, start.plus(length), now);
      rechain(rest, purchase.getEndsAt(), now);
    } else if (isUpgrade(purchase.snapshot(), current)) {
      extensions.forEach(s -> s.supersede(now));
      purchase.activate(now, now.plus(length), now);
      rechain(rest, purchase.getEndsAt(), now);
    } else {
      Instant start = chain.getLast().getEndsAt();
      purchase.activate(start, start.plus(length), now);
    }
  }

  /** The user's running or scheduled paid PLANs, by start, without {@code except}. */
  static List<Subscription> chain(List<Subscription> all, Subscription except, Instant now) {
    return all.stream()
        .filter(s -> s != except)
        .filter(s -> s.getPlan().getKind() == PlanKind.PLAN)
        .filter(s ->
            s.getStatus() == SubscriptionStatus.ACTIVE
                || s.getStatus() == SubscriptionStatus.SCHEDULED)
        .filter(s -> s.getEndsAt().isAfter(now))
        .sorted(Comparator.comparing(Subscription::getStartsAt))
        .toList();
  }

  /** The chain member running now; the highest-priced if several overlap. */
  static Subscription current(List<Subscription> chain, Instant now) {
    return chain.stream()
        .filter(s -> !s.getStartsAt().isAfter(now))
        .max(Comparator.comparingLong(s -> s.snapshot().pricePaise()))
        .orElse(null);
  }

  /** {@code current} and the same-plan purchases that directly follow it. */
  static List<Subscription> extensionsOf(Subscription current, List<Subscription> chain) {
    List<Subscription> run = new ArrayList<>(List.of(current));
    String code = current.snapshot().code();
    for (Subscription s : chain) {
      if (s.getStartsAt().isAfter(current.getStartsAt())
          && code.equals(s.snapshot().code())
          && s.getStartsAt().equals(run.getLast().getEndsAt())) {
        run.add(s);
      }
    }
    return run;
  }

  /** A different plan priced at least as high as the running one starts at once. */
  static boolean isUpgrade(PlanSnapshot bought, Subscription current) {
    return !bought.code().equals(current.snapshot().code())
        && bought.pricePaise() >= current.snapshot().pricePaise();
  }

  /** What an upgrade to {@code bought} would supersede, for the credit; empty if not an upgrade. */
  static List<PaidPeriod> creditablePeriods(
      PlanSnapshot bought, List<Subscription> chain, Instant now) {
    Subscription current = current(chain, now);
    if (current == null || !isUpgrade(bought, current)) {
      return List.of();
    }
    return extensionsOf(current, chain).stream()
        .map(s ->
            new PaidPeriod(
                s.snapshot().totalPaise(),
                s.snapshot().periodDays(),
                s.getStartsAt(),
                s.getEndsAt()))
        .toList();
  }

  private static void rechain(List<Subscription> later, Instant from, Instant now) {
    Instant cursor = from;
    for (Subscription s : later) {
      s.reschedule(cursor, now);
      cursor = s.getEndsAt();
    }
  }
}
