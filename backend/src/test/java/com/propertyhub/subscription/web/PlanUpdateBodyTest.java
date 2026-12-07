package com.propertyhub.subscription.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Admin plan edit validation (REQ-005): price ≥ 0, discounts 0–90, limits ≥ 0 or absent. */
class PlanUpdateBodyTest {

  private static final jakarta.validation.ValidatorFactory FACTORY =
      Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void close() {
    FACTORY.close();
  }

  private static PlanUpdateBody body(
      long price, int quarterly, int yearly, Integer listings, Integer leads) {
    return new PlanUpdateBody(
        "Pro", price, quarterly, yearly, listings, 3, leads, true, true, true, 2, false, true, 0);
  }

  private static Set<String> invalid(PlanUpdateBody b) {
    return VALIDATOR.validate(b).stream()
        .map(ConstraintViolation::getPropertyPath)
        .map(Object::toString)
        .collect(Collectors.toSet());
  }

  @Test
  void validEditAndUnlimitedLimitsPass() {
    assertThat(invalid(body(99_900, 10, 20, 25, null))).isEmpty();
    assertThat(invalid(body(0, 0, 90, 0, 0))).isEmpty();
    assertThat(body(0, 0, 0, null, null).toTerms().maxOpenLeads()).isNull();
  }

  @Test
  void negativePriceDiscountsOutOfRangeAndNegativeLimitsFail() {
    assertThat(invalid(body(-1, 91, -1, -1, -5)))
        .containsExactlyInAnyOrder(
            "pricePaise",
            "quarterlyDiscountPct",
            "yearlyDiscountPct",
            "maxActiveListings",
            "maxOpenLeads");
  }

  @Test
  void missingFieldsAndBlankNameFail() {
    PlanUpdateBody b =
        new PlanUpdateBody(
            " ", null, null, null, null, null, null, null, null, null, null, null, null, null);
    assertThat(invalid(b))
        .contains(
            "name", "pricePaise", "quarterlyDiscountPct", "crmEnabled", "isActive", "version");
  }
}
