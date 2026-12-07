package com.propertyhub.subscription.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;

/** Price maths of REQ-005 (r4 billing discounts, r8 upgrade credit). All amounts in paise. */
public final class PlanPricing {

  /** One prepaid period of the plan being replaced, for the upgrade credit. */
  public record PaidPeriod(long totalPaise, int periodDays, Instant startsAt, Instant endsAt) {}

  private PlanPricing() {}

  /**
   * {@code monthly x months}, less the quarterly (3) or yearly (12) discount, rounded half up to
   * the rupee.
   */
  public static long price(long monthlyPaise, int months, int quarterlyPct, int yearlyPct) {
    int discount =
        switch (months) {
          case 1 -> 0;
          case 3 -> quarterlyPct;
          case 12 -> yearlyPct;
          default -> throw new IllegalArgumentException("billing months must be 1, 3 or 12");
        };
    long scaled = Math.multiplyExact(Math.multiplyExact(monthlyPaise, months), 100L - discount);
    // scaled is paise x 100; one rupee = 100 paise -> divide by 10_000, half up.
    return (scaled + 5_000) / 10_000 * 100;
  }

  /**
   * Unused whole days of each period (from {@code now}, or from its start if later), valued pro
   * rata to what that period cost, summed and rounded down to the rupee.
   */
  public static long credit(Collection<PaidPeriod> periods, Instant now) {
    long total = 0;
    for (PaidPeriod p : periods) {
      if (p.periodDays() <= 0 || !p.endsAt().isAfter(now)) {
        continue;
      }
      Instant from = p.startsAt().isAfter(now) ? p.startsAt() : now;
      long unusedDays = Math.min(Duration.between(from, p.endsAt()).toDays(), p.periodDays());
      total += Math.multiplyExact(p.totalPaise(), unusedDays) / p.periodDays();
    }
    return total / 100 * 100;
  }

  /** What is left to pay; never negative. */
  public static long due(long pricePaise, long creditPaise) {
    return Math.max(0, pricePaise - creditPaise);
  }

  /**
   * Whole extra days of a plan that {@code leftoverPaise} buys at its daily rate ({@code price /
   * periodDays}), rounded down (REQ-005 r8, decision C).
   */
  public static int bonusDays(long leftoverPaise, long pricePaise, int periodDays) {
    if (leftoverPaise <= 0 || pricePaise <= 0 || periodDays <= 0) {
      return 0;
    }
    return (int) (Math.multiplyExact(leftoverPaise, periodDays) / pricePaise);
  }

  /** What {@code days} of a plan are worth at its daily rate, rounded down. */
  public static long valueOfDays(int days, long pricePaise, int periodDays) {
    return periodDays <= 0 ? 0 : Math.multiplyExact(pricePaise, days) / periodDays;
  }

  /**
   * Shortfall forgiven when the credit is re-decided at payment (REQ-005 r8): one day's value of
   * each superseded period plus the 100-paise rounding; just the rounding when nothing is
   * superseded.
   */
  public static long creditTolerance(Collection<PaidPeriod> superseded) {
    long tolerance = 100;
    for (PaidPeriod p : superseded) {
      if (p.periodDays() > 0) {
        tolerance += p.totalPaise() / p.periodDays();
      }
    }
    return tolerance;
  }
}
