package com.propertyhub.listing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Every editable field except pricing. Any change to it on a live listing sends the listing back to
 * review (REQ-002 rule 4). Decimals are normalised to the column scale so that equality means "no
 * change".
 */
public record ListingContent(
    TransactionType transactionType,
    PropertyType propertyType,
    String title,
    String description,
    Long cityId,
    Long localityId,
    String addressLine,
    String landmark,
    String pincode,
    BigDecimal latitude,
    BigDecimal longitude,
    boolean showExactLocation,
    BigDecimal areaValue,
    AreaUnit areaUnit,
    BigDecimal areaSqft,
    Integer bedrooms,
    Integer bathrooms,
    Integer floorNumber,
    Integer totalFloors,
    Furnishing furnishing,
    Facing facing,
    PossessionStatus possessionStatus,
    LocalDate availableFrom,
    OwnershipType ownershipType,
    Set<Long> amenityIds,
    Map<String, Object> attributes) {

  public ListingContent {
    latitude = scale(latitude, 6);
    longitude = scale(longitude, 6);
    areaValue = scale(areaValue, 2);
    areaSqft = scale(areaSqft, 2);
    amenityIds = amenityIds == null ? Set.of() : Set.copyOf(amenityIds);
    attributes =
        attributes == null || attributes.isEmpty()
            ? null
            : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
  }

  private static BigDecimal scale(BigDecimal value, int scale) {
    return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
  }
}
