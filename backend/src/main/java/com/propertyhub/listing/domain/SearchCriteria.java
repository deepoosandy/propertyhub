package com.propertyhub.listing.domain;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Resolved search filters. Null (or empty, for the sets) means "no filter"; {@code text} is the
 * already sanitised full-text query. Only ACTIVE, not deleted listings of {@code cityId} match,
 * never those in {@code hiddenLocalityIds} (inactive localities).
 */
public record SearchCriteria(
    long cityId,
    Set<Long> localityIds,
    Set<Long> hiddenLocalityIds,
    TransactionType transactionType,
    Set<PropertyType> propertyTypes,
    Long minPrice,
    Long maxPrice,
    Set<Integer> bedrooms,
    BigDecimal minAreaSqft,
    BigDecimal maxAreaSqft,
    Furnishing furnishing,
    PosterType posterType,
    String text,
    SearchSort sort) {

  public SearchCriteria {
    localityIds = localityIds == null ? Set.of() : Set.copyOf(localityIds);
    hiddenLocalityIds = hiddenLocalityIds == null ? Set.of() : Set.copyOf(hiddenLocalityIds);
    propertyTypes = propertyTypes == null ? Set.of() : Set.copyOf(propertyTypes);
    bedrooms = bedrooms == null ? Set.of() : Set.copyOf(bedrooms);
    sort = sort == null ? SearchSort.RELEVANCE : sort;
  }
}
