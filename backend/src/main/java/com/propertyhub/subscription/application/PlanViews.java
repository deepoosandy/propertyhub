package com.propertyhub.subscription.application;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.propertyhub.subscription.domain.Plan;
import com.propertyhub.subscription.domain.PlanSnapshot;
import java.time.Instant;

/** Response shapes of the subscription endpoints (contract: Plan, AdminPlan, Subscription). */
public final class PlanViews {

  public record PlanView(
      String code,
      String audience,
      String kind,
      String name,
      long pricePaise,
      int durationDays,
      int quarterlyDiscountPct,
      int yearlyDiscountPct,
      Integer maxActiveListings,
      Integer maxOperatingCities,
      Integer maxOpenLeads,
      boolean crmEnabled,
      boolean smsReminders,
      boolean dailySummarySms,
      int featuredPerMonth,
      boolean priorityReview) {

    /** A plan as bought or as effective now, with {@code maxActiveListings} as given. */
    static PlanView of(PlanSnapshot p, Integer maxActiveListings) {
      return new PlanView(
          p.code(),
          p.audience(),
          p.kind(),
          p.name(),
          p.pricePaise(),
          p.durationDays(),
          p.quarterlyDiscountPct(),
          p.yearlyDiscountPct(),
          maxActiveListings,
          p.maxOperatingCities(),
          p.maxOpenLeads(),
          p.crmEnabled(),
          p.smsReminders(),
          p.dailySummarySms(),
          p.featuredPerMonth(),
          p.priorityReview());
    }

    static PlanView of(Plan p) {
      return new PlanView(
          p.getCode(),
          p.getAudience().name(),
          p.getKind().name(),
          p.getName(),
          p.getPricePaise(),
          p.getDurationDays(),
          p.getQuarterlyDiscountPct(),
          p.getYearlyDiscountPct(),
          p.getMaxActiveListings(),
          p.getMaxOperatingCities(),
          p.getMaxOpenLeads(),
          p.isCrmEnabled(),
          p.isSmsReminders(),
          p.isDailySummarySms(),
          p.getFeaturedPerMonth(),
          p.isPriorityReview());
    }
  }

  public record AdminPlanView(
      @JsonUnwrapped PlanView plan,
      @JsonProperty("isActive") boolean isActive,
      int sortOrder,
      int version) {

    static AdminPlanView of(Plan p) {
      return new AdminPlanView(PlanView.of(p), p.isActive(), p.getSortOrder(), p.getVersion());
    }
  }

  public record UsageView(long activeListings, long openLeads, long featuredThisMonth) {}

  /** Contract Subscription.lastPaid: the paid plan that ended recently (offer Renew). */
  public record LastPaidView(String planCode, Instant endedAt) {}

  /** Contract PaymentResult. */
  public record PaymentResultView(
      String paymentId, String paymentStatus, String planCode, SubscriptionView subscription) {}

  /** Contract Checkout; payment fields only when {@code result} is PAYMENT_REQUIRED. */
  public record CheckoutView(
      String result,
      String planCode,
      Integer billingMonths,
      long amountPaise,
      long creditPaise,
      int bonusDays,
      String currency,
      String paymentId,
      String gateway,
      String gatewayOrderId,
      String gatewayKey) {}

  /** Contract FeatureResult. */
  public record FeatureResultView(
      String propertyId, Instant featuredUntil, int usedThisMonth, int featuredPerMonth) {}

  public record SubscriptionView(
      PlanView plan,
      String status,
      String source,
      Instant endsAt,
      UsageView usage,
      LastPaidView lastPaid) {}

  private PlanViews() {}
}
