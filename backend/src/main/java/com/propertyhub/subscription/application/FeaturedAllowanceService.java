package com.propertyhub.subscription.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.subscription.api.FeaturedListingPort;
import com.propertyhub.subscription.api.FeaturedListingPort.FeatureTarget;
import com.propertyhub.subscription.application.PlanViews.FeatureResultView;
import com.propertyhub.subscription.domain.PlanCodes;
import com.propertyhub.subscription.domain.SubscriptionErrors;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Broker monthly featured allowance (REQ-005 r4, r8): the effective plan's featuredPerMonth per
 * calendar month in {@code app.payment.time-zone}, one {@code featured_uses} row per listing and
 * month. A featured period lasts as long as the OWNER_FEATURED boost (its durationDays, 15 days at
 * launch). The user's rows of the month are locked first, so concurrent requests cannot overspend.
 */
@Service
public class FeaturedAllowanceService {

  private static final Logger log = LoggerFactory.getLogger(FeaturedAllowanceService.class);

  private final IdentityApi identity;
  private final EntitlementService entitlements;
  private final SubscriptionRepository subscriptions;
  private final CheckoutService checkout;
  private final FeaturedListingPort listings;
  private final PaymentProperties props;
  private final Clock clock;

  public FeaturedAllowanceService(
      IdentityApi identity,
      EntitlementService entitlements,
      SubscriptionRepository subscriptions,
      CheckoutService checkout,
      FeaturedListingPort listings,
      PaymentProperties props,
      Clock clock) {
    this.identity = identity;
    this.entitlements = entitlements;
    this.subscriptions = subscriptions;
    this.checkout = checkout;
    this.listings = listings;
    this.props = props;
    this.clock = clock;
  }

  @Transactional
  public FeatureResultView feature(CurrentUser caller, String propertyPublicId) {
    long userId =
        identity
            .findActiveUserId(caller.publicId())
            .orElseThrow(UnauthorizedException::authenticationRequired);
    FeatureTarget target = checkout.target(userId, propertyPublicId);
    Instant now = clock.instant();
    LocalDate month = monthOf(now, props.zone());
    int allowance = entitlements.effectivePlan(userId).featuredPerMonth();
    List<Long> used = subscriptions.lockFeaturedUses(userId, month);
    boolean again = used.contains(target.id());
    if (again && target.featuredUntil() != null && target.featuredUntil().isAfter(now)) {
      throw new ConflictException(
          SubscriptionErrors.ALREADY_FEATURED, "This listing is already featured");
    }
    if (!again) {
      if (used.size() >= allowance) {
        throw new ConflictException(
                SubscriptionErrors.FEATURED_LIMIT_REACHED,
                "Your plan's featured listings for this month are used up")
            .withProperty("featuredPerMonth", allowance);
      }
      subscriptions.insertFeaturedUse(userId, target.id(), month, now);
    }
    Instant until =
        listings
            .feature(target.id(), Duration.ofDays(featuredDays()), now)
            .orElseThrow(() -> new IllegalStateException("listing vanished while locked"));
    int usedNow = again ? used.size() : used.size() + 1;
    log.info(
        "event=listing_featured_by_allowance propertyId={} month={} used={} allowance={}",
        target.publicId(),
        month,
        usedNow,
        allowance);
    return new FeatureResultView(target.publicId(), until, usedNow, allowance);
  }

  /**
   * First day of the calendar month of {@code now} in {@code zone} ({@code featured_uses.month}).
   */
  static LocalDate monthOf(Instant now, java.time.ZoneId zone) {
    return now.atZone(zone).toLocalDate().withDayOfMonth(1);
  }

  private int featuredDays() {
    return entitlements.plan(PlanCodes.OWNER_FEATURED).getDurationDays();
  }
}
