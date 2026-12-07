package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.subscription.api.CrmEntitlement.Decision;
import com.propertyhub.subscription.api.PlanEntitlements;
import com.propertyhub.subscription.api.PlanEntitlements.Source;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanRepository;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.support.MutableClock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

class EntitlementServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

  private final IdentityApi identity = mock(IdentityApi.class);
  private final PlanRepository plans = mock(PlanRepository.class);
  private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
  private final MutableClock clock = new MutableClock(NOW);

  private EntitlementService service(String offerEnd) {
    return new EntitlementService(
        identity, plans, subscriptions, new SubscriptionProperties(offerEnd), clock);
  }

  private final EntitlementService service = service("");

  private void user(boolean active, Set<String> roles, String status) {
    when(identity.findUser(5L))
        .thenReturn(Optional.of(new UserRef(5L, "01U", "U", active, roles, status, null)));
  }

  static Plan plan(String code, Integer listings, Integer leads, boolean sms) {
    Plan p = BeanUtils.instantiateClass(Plan.class);
    ReflectionTestUtils.setField(p, "code", code);
    ReflectionTestUtils.setField(p, "maxActiveListings", listings);
    ReflectionTestUtils.setField(p, "maxOpenLeads", leads);
    ReflectionTestUtils.setField(p, "smsReminders", sms);
    ReflectionTestUtils.setField(p, "dailySummarySms", sms);
    ReflectionTestUtils.setField(p, "crmEnabled", true);
    return p;
  }

  @Test
  void verifiedActiveBrokerIsGranted() {
    user(true, Set.of("USER", "BROKER"), "VERIFIED");
    when(plans.findByCode("BROKER_PRO"))
        .thenReturn(Optional.of(plan("BROKER_PRO", 25, null, true)));
    assertThat(service.crmEntitlement(5L).decision()).isEqualTo(Decision.GRANTED);
    assertThat(service.hasCrmAccess(5L)).isTrue();
  }

  @Test
  void verifiedBrokerWhosePlanHasNoCrmIsRefused() {
    user(true, Set.of("USER", "BROKER"), "VERIFIED");
    Plan pro = plan("BROKER_PRO", 25, null, true);
    ReflectionTestUtils.setField(pro, "crmEnabled", false);
    when(plans.findByCode("BROKER_PRO")).thenReturn(Optional.of(pro));
    var e = service.crmEntitlement(5L);
    assertThat(e.decision()).isEqualTo(Decision.PLAN_WITHOUT_CRM);
    assertThat(e.granted()).isFalse();
  }

  @Test
  void unverifiedBrokerGetsItsStatus() {
    user(true, Set.of("BROKER"), "REJECTED");
    var e = service.crmEntitlement(5L);
    assertThat(e.decision()).isEqualTo(Decision.BROKER_NOT_VERIFIED);
    assertThat(e.brokerVerificationStatus()).isEqualTo("REJECTED");
  }

  @Test
  void ownersInactiveAndUnknownUsersAreNotBrokers() {
    user(true, Set.of("USER"), null);
    assertThat(service.crmEntitlement(5L).decision()).isEqualTo(Decision.NOT_BROKER);
    user(false, Set.of("BROKER"), "VERIFIED");
    assertThat(service.crmEntitlement(5L).decision()).isEqualTo(Decision.NOT_BROKER);
    when(identity.findUser(6L)).thenReturn(Optional.empty());
    assertThat(service.hasCrmAccess(6L)).isFalse();
  }

  @Test
  void usersWithoutAVerifiedBrokerProfileAreOnOwnerFree() {
    user(true, Set.of("USER"), null);
    assertThat(service.resolve(5L))
        .isEqualTo(new EntitlementService.Resolution("OWNER_FREE", Source.FREE, null));
    user(true, Set.of("USER", "BROKER"), "PENDING");
    assertThat(service.resolve(5L).planCode()).isEqualTo("OWNER_FREE");
    user(false, Set.of("USER", "BROKER"), "VERIFIED");
    assertThat(service.resolve(5L).planCode()).isEqualTo("OWNER_FREE");
    when(identity.findUser(6L)).thenReturn(Optional.empty());
    assertThat(service.resolve(6L).planCode()).isEqualTo("OWNER_FREE");
  }

  @Test
  void verifiedBrokerIsOnProDuringTheLaunchOfferThenOnStarter() {
    user(true, Set.of("USER", "BROKER"), "VERIFIED");
    // No launch date yet: offer running, open-ended.
    assertThat(service("").resolve(5L))
        .isEqualTo(new EntitlementService.Resolution("BROKER_PRO", Source.LAUNCH_OFFER, null));

    EntitlementService dated = service("2026-12-05T10:00:01Z");
    assertThat(dated.resolve(5L))
        .isEqualTo(
            new EntitlementService.Resolution(
                "BROKER_PRO", Source.LAUNCH_OFFER, Instant.parse("2026-12-05T10:00:01Z")));
    clock.advance(java.time.Duration.ofSeconds(1)); // the end instant itself is past the offer
    assertThat(dated.resolve(5L))
        .isEqualTo(new EntitlementService.Resolution("BROKER_STARTER", Source.FREE, null));
  }

  @Test
  void effectivePlanCarriesThePlanRowValues() {
    user(true, Set.of("USER", "BROKER"), "VERIFIED");
    when(plans.findByCode("BROKER_STARTER"))
        .thenReturn(Optional.of(plan("BROKER_STARTER", 5, 50, false)));
    PlanEntitlements e = service("2026-01-01T00:00:00Z").effectivePlan(5L);
    assertThat(e.planCode()).isEqualTo("BROKER_STARTER");
    assertThat(e.source()).isEqualTo(Source.FREE);
    assertThat(e.maxActiveListings()).isEqualTo(5);
    assertThat(e.maxOpenLeads()).isEqualTo(50);
    assertThat(e.smsReminders()).isFalse();
  }

  @Test
  void invalidOfferEndFailsAtStartupAndBlankMeansUnset() {
    org.junit.jupiter.api.Assertions.assertThrows(
        RuntimeException.class, () -> new SubscriptionProperties("next spring"));
    assertThat(new SubscriptionProperties("  ").launchOfferEnd()).isNull();
    assertThat(new SubscriptionProperties(null).launchOfferEnd()).isNull();
  }

  @Test
  void limitsAllowOneMoreBelowTheLimitAndAlwaysWhenUnlimited() {
    assertThat(PlanEntitlements.allowsOneMore(1, 0)).isTrue();
    assertThat(PlanEntitlements.allowsOneMore(1, 1)).isFalse();
    assertThat(PlanEntitlements.allowsOneMore(0, 0)).isFalse();
    assertThat(PlanEntitlements.allowsOneMore(null, 1_000)).isTrue();
  }

  private com.propertyhub.subscription.domain.Subscription bought(
      Plan plan, Instant start, Instant end) {
    var s =
        com.propertyhub.subscription.domain.Subscription.pending(
            5L,
            plan,
            com.propertyhub.subscription.domain.PlanSnapshot.of(plan, plan.getPricePaise(), 30),
            1,
            null);
    s.activate(start, end, NOW);
    return s;
  }

  @Test
  void aRunningPaidPlanWinsWithItsFrozenLimits() {
    user(true, Set.of("USER", "BROKER"), "VERIFIED");
    Plan business =
        ActivationServiceTest.plan(
            "BROKER_BUSINESS", com.propertyhub.subscription.domain.PlanKind.PLAN, 249_900, 30);
    ReflectionTestUtils.setField(business, "maxActiveListings", 75);
    ReflectionTestUtils.setField(business, "featuredPerMonth", 6);
    var running = bought(business, NOW.minusSeconds(60), NOW.plus(java.time.Duration.ofDays(30)));
    var later = bought(business, running.getEndsAt(), running.getEndsAt().plusSeconds(60));
    when(subscriptions.findRunning(
            org.mockito.ArgumentMatchers.eq(5L),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq(NOW)))
        .thenReturn(java.util.List.of(running, later));
    ReflectionTestUtils.setField(business, "maxActiveListings", 1); // later admin edit
    PlanEntitlements e = service.effectivePlan(5L);
    assertThat(e.planCode()).isEqualTo("BROKER_BUSINESS");
    assertThat(e.source()).isEqualTo(Source.PAID);
    assertThat(e.endsAt()).isEqualTo(running.getEndsAt());
    assertThat(e.maxActiveListings()).isEqualTo(75);
    assertThat(e.featuredPerMonth()).isEqualTo(6);

    // a broker plan stops applying when the broker is no longer verified
    user(true, Set.of("USER", "BROKER"), "REJECTED");
    assertThat(service.resolve(5L).planCode()).isEqualTo("OWNER_FREE");
  }

  @Test
  void runningExtraListingsAddSlotsToTheOwnerPlan() {
    user(true, Set.of("USER"), null);
    when(plans.findByCode("OWNER_FREE"))
        .thenReturn(Optional.of(plan("OWNER_FREE", 1, null, false)));
    Plan extra =
        ActivationServiceTest.plan(
            "OWNER_EXTRA_LISTING", com.propertyhub.subscription.domain.PlanKind.ADD_ON, 29_900, 90);
    var a = bought(extra, NOW.minusSeconds(60), NOW.plusSeconds(600));
    var b = bought(extra, NOW.minusSeconds(60), NOW.plusSeconds(600));
    when(subscriptions.findRunning(
            org.mockito.ArgumentMatchers.eq(5L),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq(NOW)))
        .thenReturn(java.util.List.of(a, b));
    assertThat(service.effectivePlan(5L).maxActiveListings()).isEqualTo(3);
    assertThat(service.resolve(5L).extraListings()).isEqualTo(2);
  }
}
