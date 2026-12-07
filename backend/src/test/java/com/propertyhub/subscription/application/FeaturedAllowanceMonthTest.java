package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.subscription.api.FeaturedListingPort;
import com.propertyhub.subscription.api.FeaturedListingPort.FeatureTarget;
import com.propertyhub.subscription.api.PlanEntitlements;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanCodes;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** QA T-027b: the broker featured allowance month is the IST calendar month (REQ-005 r4). */
class FeaturedAllowanceMonthTest {

  private static final CurrentUser CALLER = new CurrentUser("01BROKER", Set.of("BROKER"));
  private static final long USER = 7L;
  private static final long LISTING = 70L;

  private final IdentityApi identity = mock(IdentityApi.class);
  private final EntitlementService entitlements = mock(EntitlementService.class);
  private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
  private final CheckoutService checkout = mock(CheckoutService.class);
  private final FeaturedListingPort listings = mock(FeaturedListingPort.class);

  private FeaturedAllowanceService at(String instant, int allowance) {
    when(identity.findActiveUserId(CALLER.publicId())).thenReturn(Optional.of(USER));
    when(checkout.target(USER, "L1")).thenReturn(new FeatureTarget(LISTING, "L1", true, null));
    PlanEntitlements plan = mock(PlanEntitlements.class);
    when(plan.featuredPerMonth()).thenReturn(allowance);
    when(entitlements.effectivePlan(USER)).thenReturn(plan);
    Plan boost = mock(Plan.class);
    when(boost.getDurationDays()).thenReturn(15);
    when(entitlements.plan(PlanCodes.OWNER_FEATURED)).thenReturn(boost);
    Instant now = Instant.parse(instant);
    when(listings.feature(eq(LISTING), any(Duration.class), any()))
        .thenReturn(Optional.of(now.plus(Duration.ofDays(15))));
    PaymentProperties props = new PaymentProperties(null, "Asia/Kolkata", null, 0);
    return new FeaturedAllowanceService(
        identity,
        entitlements,
        subscriptions,
        checkout,
        listings,
        props,
        Clock.fixed(now, ZoneOffset.UTC));
  }

  @Test
  void midnightIstStartsANewMonth() {
    // 2026-12-31T18:30Z is 2027-01-01 00:00 IST
    var service = at("2026-12-31T18:30:00Z", 2);
    when(subscriptions.lockFeaturedUses(USER, LocalDate.of(2027, 1, 1))).thenReturn(List.of());
    var result = service.feature(CALLER, "L1");
    assertThat(result.usedThisMonth()).isEqualTo(1);
    verify(subscriptions)
        .insertFeaturedUse(eq(USER), eq(LISTING), eq(LocalDate.of(2027, 1, 1)), any());
    verify(listings).feature(LISTING, Duration.ofDays(15), Instant.parse("2026-12-31T18:30:00Z"));
  }

  @Test
  void oneSecondBeforeIstMidnightIsStillTheOldMonth() {
    var service = at("2026-12-31T18:29:59Z", 2);
    when(subscriptions.lockFeaturedUses(USER, LocalDate.of(2026, 12, 1)))
        .thenReturn(List.of(71L, 72L));
    assertThatThrownBy(() -> service.feature(CALLER, "L1"))
        .isInstanceOf(ConflictException.class)
        .hasFieldOrPropertyWithValue("code", "FEATURED_LIMIT_REACHED");
    verify(subscriptions, never()).insertFeaturedUse(anyLong(), anyLong(), any(), any());
    verify(listings, never()).feature(anyLong(), any(), any());
  }
}
