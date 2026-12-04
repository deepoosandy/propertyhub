package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.AreaUnit;
import com.propertyhub.listing.domain.ListingErrors;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.shared.web.BusinessRuleException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Normalises an area to sqft; BIGHA/BISWA use the city's configured sizes. */
final class AreaCalculator {

  /** properties.area_sqft is DECIMAL(14, 2). */
  private static final int MAX_INTEGER_DIGITS = 12;

  private AreaCalculator() {}

  static BigDecimal toSqft(BigDecimal value, AreaUnit unit, CityRef city) {
    BigDecimal factor =
        switch (unit) {
          case BIGHA -> city.bighaInSqft();
          case BISWA -> city.biswaInSqft();
          default -> unit.fixedSqft();
        };
    if (factor == null) {
      throw new BusinessRuleException(
          ListingErrors.AREA_UNIT_NOT_SUPPORTED,
          unit + " is not configured for " + city.name() + "; use another unit");
    }
    BigDecimal sqft = value.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    if (sqft.signum() <= 0 || sqft.precision() - sqft.scale() > MAX_INTEGER_DIGITS) {
      throw new BusinessRuleException(ListingErrors.AREA_OUT_OF_RANGE, "Area is out of range");
    }
    return sqft;
  }
}
