package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.Furnishing;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.SearchSort;
import com.propertyhub.listing.domain.TransactionType;
import java.math.BigDecimal;
import java.util.List;

/** Raw {@code GET /properties} filters (slugs, not ids); null means "no filter". */
public record SearchQuery(
    String city,
    List<String> localities,
    TransactionType transactionType,
    List<PropertyType> propertyTypes,
    Long minPrice,
    Long maxPrice,
    List<Integer> bedrooms,
    BigDecimal minAreaSqft,
    BigDecimal maxAreaSqft,
    Furnishing furnishing,
    PosterType posterType,
    String q,
    SearchSort sort) {}
