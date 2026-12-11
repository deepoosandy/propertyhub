package com.propertyhub.subscription.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.subscription.api.UsageCounter;
import com.propertyhub.subscription.api.UsageMetric;
import com.propertyhub.subscription.application.PlanViews.AdminPlanView;
import com.propertyhub.subscription.application.PlanViews.LastPaidView;
import com.propertyhub.subscription.application.PlanViews.PlanView;
import com.propertyhub.subscription.application.PlanViews.SubscriptionView;
import com.propertyhub.subscription.application.PlanViews.UsageView;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanAudience;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.PlanRepository;
import com.propertyhub.subscription.domain.PlanSnapshot;
import com.propertyhub.subscription.domain.PlanTerms;
import com.propertyhub.subscription.domain.SubscriptionErrors;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.subscription.domain.SubscriptionStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Plan catalogue, admin plan edits and "my plan" (REQ-005). */
@Service
public class PlanService {

  private static final Logger log = LoggerFactory.getLogger(PlanService.class);
  static final String ADMIN = "ADMIN";

  private final PlanRepository plans;
  private final EntitlementService entitlements;
  private final IdentityApi identity;
  private final Map<UsageMetric, UsageCounter> counters = new EnumMap<>(UsageMetric.class);
  private final SubscriptionRepository subscriptions;
  private final PaymentProperties paymentProps;
  private final Clock clock;

  /**
   * Contract Subscription.lastPaid: plans that ended within this window are offered for renewal.
   */
  static final Duration LAST_PAID_WINDOW = Duration.ofDays(30);

  public PlanService(
      PlanRepository plans,
      EntitlementService entitlements,
      IdentityApi identity,
      List<UsageCounter> counters,
      SubscriptionRepository subscriptions,
      PaymentProperties paymentProps,
      Clock clock) {
    this.subscriptions = subscriptions;
    this.paymentProps = paymentProps;
    this.plans = plans;
    this.entitlements = entitlements;
    this.identity = identity;
    counters.forEach(c -> this.counters.put(c.metric(), c));
    this.clock = clock;
  }

  /** Active plans, optionally of one audience, by sort order. */
  @Transactional(readOnly = true)
  public List<PlanView> catalogue(PlanAudience audience) {
    List<Plan> rows =
        audience == null
            ? plans.findByActiveTrueOrderBySortOrderAscIdAsc()
            : plans.findByActiveTrueAndAudienceOrderBySortOrderAscIdAsc(audience);
    return rows.stream().map(PlanView::of).toList();
  }

  @Transactional(readOnly = true)
  public SubscriptionView mySubscription(CurrentUser caller) {
    long userId =
        identity
            .findActiveUserId(caller.publicId())
            .orElseThrow(UnauthorizedException::authenticationRequired);
    return subscriptionOf(userId);
  }

  /** The effective plan of a user (internal id) as contract Subscription. */
  @Transactional(readOnly = true)
  public SubscriptionView subscriptionOf(long userId) {
    EntitlementService.Resolution r = entitlements.resolve(userId);
    PlanSnapshot plan =
        r.paid() != null ? r.paid() : PlanSnapshot.of(entitlements.plan(r.planCode()), 0, 0);
    Instant now = clock.instant();
    UsageView usage =
        new UsageView(
            count(UsageMetric.ACTIVE_LISTINGS, userId),
            count(UsageMetric.OPEN_LEADS, userId),
            subscriptions.countFeaturedUses(
                userId, FeaturedAllowanceService.monthOf(now, paymentProps.zone())));
    PlanView view =
        PlanView.of(
            plan, EntitlementService.withExtra(plan.maxActiveListings(), r.extraListings()));
    return new SubscriptionView(
        view,
        "ACTIVE",
        r.source().name(),
        r.endsAt(),
        usage,
        r.paid() == null ? lastPaid(userId, now) : null);
  }

  /** The most recent paid PLAN that ended within {@link #LAST_PAID_WINDOW}; null if none. */
  private LastPaidView lastPaid(long userId, Instant now) {
    return subscriptions
        .findEndedPlans(
            userId,
            PlanKind.PLAN,
            List.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.EXPIRED),
            now.minus(LAST_PAID_WINDOW),
            now,
            PageRequest.of(0, 1))
        .stream()
        .findFirst()
        .map(s -> new LastPaidView(s.snapshot().code(), s.getEndsAt()))
        .orElse(null);
  }

  @Transactional(readOnly = true)
  public List<AdminPlanView> adminList(CurrentUser caller) {
    requireAdmin(caller);
    return plans.findAllByOrderBySortOrderAscIdAsc().stream().map(AdminPlanView::of).toList();
  }

  /** Full replacement of the editable fields; stale {@code expectedVersion} → VERSION_CONFLICT. */
  @Transactional
  public AdminPlanView update(
      CurrentUser caller, String code, PlanTerms terms, int expectedVersion) {
    requireAdmin(caller);
    Plan plan =
        plans
            .findByCode(code)
            .orElseThrow(
                () -> new NotFoundException(SubscriptionErrors.PLAN_NOT_FOUND, "Plan not found"));
    if (plan.getVersion() != expectedVersion) {
      throw new ConflictException(
          SubscriptionErrors.VERSION_CONFLICT, "The plan was changed by someone else; reload it");
    }
    plan.edit(terms, clock.instant());
    plans.flush();
    log.info(
        "event=plan_updated code={} version={} adminId={}",
        plan.getCode(),
        plan.getVersion(),
        caller.publicId());
    return AdminPlanView.of(plan);
  }

  private long count(UsageMetric metric, long userId) {
    UsageCounter counter = counters.get(metric);
    return counter == null ? 0 : counter.count(userId);
  }

  private static void requireAdmin(CurrentUser caller) {
    if (!caller.hasRole(ADMIN)) {
      throw new ForbiddenException("FORBIDDEN", "Not allowed");
    }
  }
}
