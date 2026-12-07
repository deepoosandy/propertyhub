package com.propertyhub.subscription.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.subscription.api.CrmEntitlement;
import com.propertyhub.subscription.api.CrmEntitlement.Decision;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.subscription.api.PlanEntitlements;
import com.propertyhub.subscription.api.PlanEntitlements.Source;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanAudience;
import com.propertyhub.subscription.domain.PlanCodes;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.PlanRepository;
import com.propertyhub.subscription.domain.PlanSnapshot;
import com.propertyhub.subscription.domain.Subscription;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.subscription.domain.SubscriptionStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CRM access (REQ-003 r1: every VERIFIED broker) and the effective plan (REQ-005). A bought PLAN
 * running now wins (its audience must still fit the user: broker plans need a VERIFIED broker).
 * Otherwise the plan is computed: OWNER_FREE without a VERIFIED broker profile; a VERIFIED broker
 * gets BROKER_PRO while the launch offer runs ({@code app.subscription.launch-offer-ends-at} unset
 * or in the future), else BROKER_STARTER. Owners get one extra active-listing slot per running
 * OWNER_EXTRA_LISTING add-on. The plan row is read even when inactive (is_active only hides it from
 * the catalogue).
 */
@Service
public class EntitlementService implements EntitlementApi {

  static final String OWNER_FREE = PlanCodes.OWNER_FREE;
  static final String BROKER_STARTER = PlanCodes.BROKER_STARTER;
  static final String BROKER_PRO = PlanCodes.BROKER_PRO;

  static final List<SubscriptionStatus> RUNNING =
      List.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.SCHEDULED);

  /**
   * Which plan applies and why; {@code endsAt} null when open-ended; {@code paid} the bought plan
   * (null when free); {@code extraListings} slots from running extra-listing add-ons (owners).
   */
  public record Resolution(
      String planCode, Source source, Instant endsAt, PlanSnapshot paid, int extraListings) {

    public Resolution(String planCode, Source source, Instant endsAt) {
      this(planCode, source, endsAt, null, 0);
    }
  }

  private final IdentityApi identity;
  private final PlanRepository plans;
  private final SubscriptionRepository subscriptions;
  private final SubscriptionProperties props;
  private final Clock clock;

  public EntitlementService(
      IdentityApi identity,
      PlanRepository plans,
      SubscriptionRepository subscriptions,
      SubscriptionProperties props,
      Clock clock) {
    this.identity = identity;
    this.plans = plans;
    this.subscriptions = subscriptions;
    this.props = props;
    this.clock = clock;
  }

  @Override
  public CrmEntitlement crmEntitlement(long userId) {
    UserRef user = identity.findUser(userId).orElse(null);
    if (user == null || !user.active() || !user.hasRole(UserRef.ROLE_BROKER)) {
      return new CrmEntitlement(
          Decision.NOT_BROKER, user == null ? null : user.brokerVerificationStatus());
    }
    if (!user.isVerifiedBroker()) {
      return new CrmEntitlement(Decision.BROKER_NOT_VERIFIED, user.brokerVerificationStatus());
    }
    if (!effectivePlan(userId).crmEnabled()) {
      return new CrmEntitlement(Decision.PLAN_WITHOUT_CRM, user.brokerVerificationStatus());
    }
    return new CrmEntitlement(Decision.GRANTED, user.brokerVerificationStatus());
  }

  @Override
  @Transactional(readOnly = true)
  public PlanEntitlements effectivePlan(long userId) {
    Resolution r = resolve(userId);
    PlanSnapshot p = r.paid() != null ? r.paid() : PlanSnapshot.of(plan(r.planCode()), 0, 0);
    return new PlanEntitlements(
        p.code(),
        r.source(),
        r.endsAt(),
        withExtra(p.maxActiveListings(), r.extraListings()),
        p.maxOperatingCities(),
        p.maxOpenLeads(),
        p.crmEnabled(),
        p.smsReminders(),
        p.dailySummarySms(),
        p.featuredPerMonth(),
        p.priorityReview());
  }

  /** {@code base + extra}; unlimited stays unlimited. */
  static Integer withExtra(Integer base, int extra) {
    return base == null ? null : base + extra;
  }

  @Transactional(readOnly = true)
  public Plan plan(String code) {
    return plans
        .findByCode(code)
        .orElseThrow(() -> new IllegalStateException("Plan " + code + " is not seeded"));
  }

  public boolean isVerifiedBroker(long userId) {
    UserRef user = identity.findUser(userId).orElse(null);
    return isVerifiedBroker(user);
  }

  private static boolean isVerifiedBroker(UserRef user) {
    return user != null
        && user.active()
        && user.hasRole(UserRef.ROLE_BROKER)
        && user.isVerifiedBroker();
  }

  /** Whether a plan of {@code audience} is meant for this user (and may be bought by them). */
  static boolean audienceFits(PlanAudience audience, boolean verifiedBroker) {
    return (audience == PlanAudience.BROKER) == verifiedBroker;
  }

  @Transactional(readOnly = true)
  public Resolution resolve(long userId) {
    boolean verifiedBroker = isVerifiedBroker(identity.findUser(userId).orElse(null));
    Instant now = clock.instant();
    List<Subscription> running = subscriptions.findRunning(userId, RUNNING, now);
    Subscription paid =
        running.stream()
            .filter(s -> s.coversInstant(now))
            .filter(s -> s.getPlan().getKind() == PlanKind.PLAN)
            .filter(s -> audienceFits(s.getPlan().getAudience(), verifiedBroker))
            .max(Comparator.comparingLong(s -> s.snapshot().pricePaise()))
            .orElse(null);
    if (paid != null) {
      PlanSnapshot snapshot = paid.snapshot();
      int extra = verifiedBroker ? 0 : extraListings(running, now);
      return new Resolution(snapshot.code(), Source.PAID, paid.getEndsAt(), snapshot, extra);
    }
    if (!verifiedBroker) {
      return new Resolution(OWNER_FREE, Source.FREE, null, null, extraListings(running, now));
    }
    Instant offerEnd = props.launchOfferEnd();
    if (offerEnd == null || now.isBefore(offerEnd)) {
      return new Resolution(BROKER_PRO, Source.LAUNCH_OFFER, offerEnd);
    }
    return new Resolution(BROKER_STARTER, Source.FREE, null);
  }

  private static int extraListings(List<Subscription> running, Instant now) {
    int extra = 0;
    for (Subscription s : running) {
      if (s.coversInstant(now) && PlanCodes.OWNER_EXTRA_LISTING.equals(s.getPlan().getCode())) {
        Integer slots = s.snapshot().maxActiveListings();
        extra += slots == null ? 0 : slots;
      }
    }
    return extra;
  }
}
