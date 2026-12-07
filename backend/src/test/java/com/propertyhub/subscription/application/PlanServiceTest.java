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
  private final UsageCounter listings = counter(UsageMetric.ACTIVE_LISTINGS, 3);
  private final PlanService service =
      new PlanService(
          plans,
          entitlements,
          identity,
          List.of(listings),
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
  }
}
