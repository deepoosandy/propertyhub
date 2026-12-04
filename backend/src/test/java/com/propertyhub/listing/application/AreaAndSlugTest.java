package com.propertyhub.listing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.propertyhub.listing.domain.AreaUnit;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.shared.web.BusinessRuleException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class AreaAndSlugTest {

  private static final CityRef NO_FACTORS =
      new CityRef(1L, "C1", "lucknow", "Lucknow", true, "Uttar Pradesh", null, null);
  private static final CityRef WITH_FACTORS =
      new CityRef(
          2L,
          "C2",
          "balrampur",
          "Balrampur",
          true,
          "Uttar Pradesh",
          new BigDecimal("27225.00"),
          new BigDecimal("1361.25"));

  @ParameterizedTest
  @CsvSource({
    "100, SQFT, 100.00",
    "100, SQYD, 900.00",
    "100, SQM, 1076.39",
    "1.5, ACRE, 65340.00",
    "0.25, SQM, 2.69"
  })
  void fixedUnitsConvertWithConstants(String value, AreaUnit unit, String sqft) {
    assertThat(AreaCalculator.toSqft(new BigDecimal(value), unit, NO_FACTORS))
        .isEqualByComparingTo(sqft);
  }

  @Test
  void bighaAndBiswaUseTheCityFactors() {
    assertThat(AreaCalculator.toSqft(new BigDecimal("2"), AreaUnit.BIGHA, WITH_FACTORS))
        .isEqualByComparingTo("54450.00");
    assertThat(AreaCalculator.toSqft(new BigDecimal("3"), AreaUnit.BISWA, WITH_FACTORS))
        .isEqualByComparingTo("4083.75");
  }

  @ParameterizedTest
  @EnumSource(
      value = AreaUnit.class,
      names = {"BIGHA", "BISWA"})
  void localUnitWithoutCityFactorIsNotSupported(AreaUnit unit) {
    assertThatThrownBy(() -> AreaCalculator.toSqft(BigDecimal.ONE, unit, NO_FACTORS))
        .isInstanceOfSatisfying(
            BusinessRuleException.class,
            e -> assertThat(e.getCode()).isEqualTo("AREA_UNIT_NOT_SUPPORTED"));
  }

  @Test
  void areaBeyondTheColumnIsRejected() {
    assertThatThrownBy(
            () -> AreaCalculator.toSqft(new BigDecimal("9999999.99"), AreaUnit.BIGHA, bigCity()))
        .isInstanceOfSatisfying(
            BusinessRuleException.class,
            e -> assertThat(e.getCode()).isEqualTo("AREA_OUT_OF_RANGE"));
  }

  private static CityRef bigCity() {
    return new CityRef(3L, "C3", "x", "X", true, "S", new BigDecimal("9999999999.99"), null);
  }

  @Test
  void slugFromTitleAndLocality() {
    assertThat(Slugs.of("2 BHK Flat, Near Metro!", "Gomti Nagar"))
        .isEqualTo("2-bhk-flat-near-metro-gomti-nagar");
    assertThat(Slugs.of("Café à louer", null)).isEqualTo("cafe-a-louer");
    assertThat(Slugs.of("लखनऊ में फ्लैट", null)).isEqualTo("property");
    assertThat(Slugs.of("लखनऊ में फ्लैट", "Hazratganj")).isEqualTo("hazratganj");
    assertThat(Slugs.of("a".repeat(250), "b")).hasSize(200);
  }
}
