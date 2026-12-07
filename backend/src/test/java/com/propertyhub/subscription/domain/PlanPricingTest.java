package com.propertyhub.subscription.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.subscription.domain.PlanPricing.PaidPeriod;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlanPricingTest {

  private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

  @Test
  void monthlyQuarterlyAndYearlyPricesRoundToTheRupee() {
    assertThat(PlanPricing.price(99_900, 1, 10, 20)).isEqualTo(99_900);
    // 2997 x 0.9 = 2697.30 -> 2697
    assertThat(PlanPricing.price(99_900, 3, 10, 20)).isEqualTo(269_700);
    // 11988 x 0.8 = 9590.40 -> 9590
    assertThat(PlanPricing.price(99_900, 12, 10, 20)).isEqualTo(959_000);
    // 7497 x 0.9 = 6747.30 -> 6747
    assertThat(PlanPricing.price(249_900, 3, 10, 20)).isEqualTo(674_700);
    // 1.50 x 3 at 10% off = 4.05 -> 4
    assertThat(PlanPricing.price(150, 3, 10, 0)).isEqualTo(400);
    // 4.50 -> 5 (half up)
    assertThat(PlanPricing.price(150, 3, 0, 0)).isEqualTo(500);
  }

  @Test
  void onlyOneThreeOrTwelveMonths() {
    assertThatThrownBy(() -> PlanPricing.price(99_900, 6, 10, 20))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void creditIsUnusedWholeDaysProRataRoundedDownToTheRupee() {
    PaidPeriod pro =
        new PaidPeriod(99_900, 30, NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)));
    // 99900 x 29 / 30 = 96570 -> 96500
    assertThat(PlanPricing.credit(List.of(pro), NOW)).isEqualTo(96_500);
    // part days are not credited: 28 days 23 h left -> 28 days
    assertThat(PlanPricing.credit(List.of(pro), NOW.plus(Duration.ofHours(1)))).isEqualTo(93_200);
    // an extension that has not started yet counts in full
    PaidPeriod next =
        new PaidPeriod(99_900, 30, pro.endsAt(), pro.endsAt().plus(Duration.ofDays(30)));
    assertThat(PlanPricing.credit(List.of(pro, next), NOW)).isEqualTo(196_400);
    // an ended period is worth nothing
    assertThat(PlanPricing.credit(List.of(pro), pro.endsAt())).isZero();
  }

  @Test
  void dueNeverGoesNegative() {
    assertThat(PlanPricing.due(249_900, 96_500)).isEqualTo(153_400);
    assertThat(PlanPricing.due(99_900, 200_000)).isZero();
  }

  @Test
  void leftoverCreditBuysWholeBonusDaysAtTheDailyRate() {
    // (956300 - 249900) x 30 / 249900 = 84.8 -> 84
    assertThat(PlanPricing.bonusDays(706_400, 249_900, 30)).isEqualTo(84);
    assertThat(PlanPricing.bonusDays(8_329, 249_900, 30)).isZero(); // under one day's value
    assertThat(PlanPricing.bonusDays(0, 249_900, 30)).isZero();
    assertThat(PlanPricing.valueOfDays(84, 249_900, 30)).isEqualTo(699_720);
  }
}
