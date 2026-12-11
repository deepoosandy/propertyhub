package com.propertyhub.listing.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Listing view shapes other modules may use (contract {@code PropertySummary} and its parts). Enum
 * values are their contract names as strings, so this package stays free of listing internals.
 */
public final class ListingSummaryViews {

  private ListingSummaryViews() {}

  /** Contract {@code Area}; {@code unit} is an AreaUnit name. */
  public record AreaView(BigDecimal value, String unit, BigDecimal sqft) {}

  /** Contract {@code City}. */
  public record CityView(String id, String name, String slug, String state) {}

  /** Contract {@code Locality}. */
  public record LocalityView(String id, String name, String slug, String pincode) {}

  /**
   * Contract {@code PropertySummary}. {@code transactionType}, {@code propertyType}, {@code status}
   * and {@code posterType} are enum names. {@code isShortlisted} is null (omitted) for anonymous
   * callers and staff views.
   */
  public record PropertySummaryView(
      String id,
      String slug,
      String title,
      String transactionType,
      String propertyType,
      String status,
      long price,
      AreaView area,
      Integer bedrooms,
      CityView city,
      LocalityView locality,
      String coverImageUrl,
      String posterType,
      @JsonProperty("isFeatured") boolean isFeatured,
      Instant featuredUntil,
      Instant publishedAt,
      int version,
      @JsonProperty("isShortlisted") @JsonInclude(JsonInclude.Include.NON_NULL)
          Boolean isShortlisted) {}
}
