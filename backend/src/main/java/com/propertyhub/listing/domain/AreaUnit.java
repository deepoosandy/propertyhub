package com.propertyhub.listing.domain;

import java.math.BigDecimal;

/**
 * Area units. Fixed units carry their exact size in sqft (physical constants, not business config);
 * BIGHA and BISWA differ by city and come from the city record.
 */
public enum AreaUnit {
  SQFT(BigDecimal.ONE),
  SQYD(new BigDecimal("9")),
  SQM(new BigDecimal("10.7639")),
  ACRE(new BigDecimal("43560")),
  BIGHA(null),
  BISWA(null);

  private final BigDecimal fixedSqft;

  AreaUnit(BigDecimal fixedSqft) {
    this.fixedSqft = fixedSqft;
  }

  /** Size of one unit in sqft, or null when it depends on the city. */
  public BigDecimal fixedSqft() {
    return fixedSqft;
  }
}
