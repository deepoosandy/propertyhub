package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.subscription.api.UsageCounter;
import com.propertyhub.subscription.api.UsageMetric;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanRepository;
import com.propertyhub.subscription.domain.PlanTerms;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

class PlanServiceTest {

  private static final CurrentUser ADMIN = new CurrentUser("01ADMIN", Set.of("USER", "ADMIN"));
  private static final CurrentUser MODERATOR = new CurrentUser("01MOD", Set.of("MODERATOR"));
  private static final PlanTerms TERMS =
      new PlanTerms("Starter+", 0, 0, 0, 10, 1, null, true, false, false, 0, false, true);

  private final PlanRepository plans = mock(PlanRepository.class);
  private final EntitlementService entitlements = mock(EntitlementService.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final com.propertyhub.subscription.domain.SubscriptionRepository subscriptions =
      mock(com.propertyhub.subscription.domain.SubscriptionRepository.class);
  private final UsageCounter listings = counter(UsageMetric.ACTIVE_LISTINGS, 3);
  private final PlanService service =
      new PlanService(
          plans,
          entitlements,
          identity,
          List.of(listings),
          subscriptions,
          new PaymentProperties(null, "Asia/Kolkata", null, 0),
          Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC));

  private static UsageCounter counter(UsageMetric metric, long value) {
    return new UsageCounter() {
      @Override
      public UsageMetric metric() {
        return metric;
      }

      @Override
      public long count(long userId) {
        return value;
      }
    };
  }

  private static void assertProblem(Runnable call, HttpStatus status, String code) {
    assertThatThrownBy(call::run)
        .isInstanceOf(ApiException.class)
        .satisfies(t -> {
          assertThat(((ApiException) t).getStatus()).isEqualTo(status);
          assertThat(((ApiException) t).getCode()).isEqualTo(code);
        });
  }

  @Test
  void onlyAdminsListOrEditPlans() {
    assertProblem(() -> service.adminList(MODERATOR), HttpStatus.FORBIDDEN, "FORBIDDEN");
    assertProblem(
        () -> service.update(MODERATOR, "BROKER_STARTER", TERMS, 0),
        HttpStatus.FORBIDDEN,
        "FORBIDDEN");
    verify(plans, never()).findByCode("BROKER_STARTER");
  }

  @Test
  void unknownPlanIsNotFoundAndStaleVersionConflicts() {
    when(plans.findByCode("NOPE")).thenReturn(Optional.empty());
    assertProblem(
        () -> service.update(ADMIN, "NOPE", TERMS, 0), HttpStatus.NOT_FOUND, "PLAN_NOT_FOUND");

    Plan starter = EntitlementServiceTest.plan("BROKER_STARTER", 5, 50, false);
    ReflectionTestUtils.setField(starter, "version", 2);
    when(plans.findByCode("BROKER_STARTER")).thenReturn(Optional.of(starter));
    assertProblem(
        () -> service.update(ADMIN, "BROKER_STARTER", TERMS, 1),
        HttpStatus.CONFLICT,
        "VERSION_CONFLICT");
    assertThat(starter.getMaxActiveListings()).isEqualTo(5);
  }

  @Test
  void adminEditReplacesTheEditableFields() {
    Plan starter = EntitlementServiceTest.plan("BROKER_STARTER", 5, 50, false);
    ReflectionTestUtils.setField(
        starter, "audience", com.propertyhub.subscription.domain.PlanAudience.BROKER);
    ReflectionTestUtils.setField(
        starter, "kind", com.propertyhub.subscription.domain.PlanKind.PLAN);
    when(plans.findByCode("BROKER_STARTER")).thenReturn(Optional.of(starter));
    var view = service.update(ADMIN, "BROKER_STARTER", TERMS, 0);
    assertThat(view.plan().name()).isEqualTo("Starter+");
    assertThat(view.plan().maxActiveListings()).isEqualTo(10);
    assertThat(view.plan().maxOpenLeads()).isNull();
    assertThat(view.plan().code()).isEqualTo("BROKER_STARTER");
  }

  @Test
  void mySubscriptionShowsThePlanAndUsageWithMissingCountersAsZero() {
    when(identity.findActiveUserId("01ADMIN")).thenReturn(Optional.of(9L));
    when(entitlements.resolve(9L))
        .thenReturn(
            new EntitlementService.Resolution(
                "BROKER_STARTER",
                com.propertyhub.subscription.api.PlanEntitlements.Source.FREE,
                null));
    Plan starter = EntitlementServiceTest.plan("BROKER_STARTER", 5, 50, false);
    ReflectionTestUtils.setField(
        starter, "audience", com.propertyhub.subscription.domain.PlanAudience.BROKER);
    ReflectionTestUtils.setField(
        starter, "kind", com.propertyhub.subscription.domain.PlanKind.PLAN);
    when(entitlements.plan("BROKER_STARTER")).thenReturn(starter);
    var view = service.mySubscription(ADMIN);
    assertThat(view.status()).isEqualTo("ACTIVE");
    assertThat(view.source()).isEqualTo("FREE");
    assertThat(view.usage().activeListings()).isEqualTo(3);
    assertThat(view.usage().openLeads()).isZero();
    assertThat(view.usage().featuredThisMonth()).isZero();
  }

  @Test
  void featuredThisMonthAndLastPaidPlan() {
    when(identity.findActiveUserId("01ADMIN")).thenReturn(Optional.of(9L));
    Plan pro = EntitlementServiceTest.plan("BROKER_PRO", 25, null, true);
    ReflectionTestUtils.setField(
        pro, "audience", com.propertyhub.subscription.domain.PlanAudience.BROKER);
    ReflectionTestUtils.setField(pro, "kind", com.propertyhub.subscription.domain.PlanKind.PLAN);
    ReflectionTestUtils.setField(pro, "name", "Pro");
    when(entitlements.plan("BROKER_PRO")).thenReturn(pro);
    when(entitlements.plan("BROKER_STARTER")).thenReturn(pro);
    // clock 2026-12-05T10:00Z: IST month December 2026
    when(subscriptions.countFeaturedUses(9L, java.time.LocalDate.parse("2026-12-01")))
        .thenReturn(2L);
    var ended =
        com.propertyhub.subscription.domain.Subscription.pending(
            9L, pro, com.propertyhub.subscription.domain.PlanSnapshot.of(pro, 99_900, 30), 1, null);
    Instant now = Instant.parse("2026-12-05T10:00:00Z");
    ended.activate(
        now.minus(java.time.Duration.ofDays(32)), now.minus(java.time.Duration.ofDays(2)), now);
    when(subscriptions.findEndedPlans(
            org.mockito.ArgumentMatchers.eq(9L),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq(now.minus(java.time.Duration.ofDays(30))),
            org.mockito.ArgumentMatchers.eq(now),
            org.mockito.ArgumentMatchers.any()))
        .thenReturn(List.of(ended));

    when(entitlements.resolve(9L))
        .thenReturn(
            new EntitlementService.Resolution(
                "BROKER_STARTER",
                com.propertyhub.subscription.api.PlanEntitlements.Source.FREE,
                null));
    var free = service.mySubscription(ADMIN);
    assertThat(free.usage().featuredThisMonth()).isEqualTo(2);
    assertThat(free.lastPaid().planCode()).isEqualTo("BROKER_PRO");
    assertThat(free.lastPaid().endedAt()).isEqualTo(now.minus(java.time.Duration.ofDays(2)));

    // while a paid plan runs there is nothing to renew
    when(entitlements.resolve(9L))
        .thenReturn(
            new EntitlementService.Resolution(
                "BROKER_PRO",
                com.propertyhub.subscription.api.PlanEntitlements.Source.PAID,
                now.plus(java.time.Duration.ofDays(10)),
                com.propertyhub.subscription.domain.PlanSnapshot.of(pro, 99_900, 30),
                0));
    assertThat(service.mySubscription(ADMIN).lastPaid()).isNull();
  }

  // QA T-032: usage.featuredThisMonth counts the IST calendar month, like the allowance itself.
  @Test
  void featuredThisMonthUsesTheIstMonthAcrossTheUtcBoundary() {
    java.time.ZoneId ist = java.time.ZoneId.of("Asia/Kolkata");
    // 30 Nov 23:59:59 IST
    assertThat(FeaturedAllowanceService.monthOf(Instant.parse("2026-11-30T18:29:59Z"), ist))
        .isEqualTo(java.time.LocalDate.parse("2026-11-01"));
    // 1 Dec 00:00 IST while UTC is still 30 Nov
    assertThat(FeaturedAllowanceService.monthOf(Instant.parse("2026-11-30T18:30:00Z"), ist))
        .isEqualTo(java.time.LocalDate.parse("2026-12-01"));

    PlanService atBoundary =
        new PlanService(
            plans,
            entitlements,
            identity,
            List.of(listings),
            subscriptions,
            new PaymentProperties(null, "Asia/Kolkata", null, 0),
            Clock.fixed(Instant.parse("2026-11-30T18:30:00Z"), ZoneOffset.UTC));
    when(identity.findActiveUserId("01ADMIN")).thenReturn(Optional.of(9L));
    Plan starter = EntitlementServiceTest.plan("BROKER_STARTER", 5, null, true);
    ReflectionTestUtils.setField(
        starter, "audience", com.propertyhub.subscription.domain.PlanAudience.BROKER);
    ReflectionTestUtils.setField(
        starter, "kind", com.propertyhub.subscription.domain.PlanKind.PLAN);
    when(entitlements.plan("BROKER_STARTER")).thenReturn(starter);
    when(entitlements.resolve(9L))
        .thenReturn(
            new EntitlementService.Resolution(
                "BROKER_STARTER",
                com.propertyhub.subscription.api.PlanEntitlements.Source.FREE,
                null));
    when(subscriptions.countFeaturedUses(9L, java.time.LocalDate.parse("2026-11-01")))
        .thenReturn(2L);
    when(subscriptions.countFeaturedUses(9L, java.time.LocalDate.parse("2026-12-01")))
        .thenReturn(0L);
    assertThat(atBoundary.mySubscription(ADMIN).usage().featuredThisMonth()).isZero();
  }
}
