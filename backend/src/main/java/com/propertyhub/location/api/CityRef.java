package com.propertyhub.location.api;

import java.math.BigDecimal;

/**
 * City reference for other modules. {@code id} is internal (store it as {@code cityId}); never
 * expose it in APIs, use {@code publicId}/{@code slug} instead. {@code bighaInSqft}/{@code
 * biswaInSqft} are the city's local land-unit sizes, null when not configured.
 */
public record CityRef(
    Long id,
    String publicId,
    String slug,
    String name,
    boolean active,
    String stateName,
    BigDecimal bighaInSqft,
    BigDecimal biswaInSqft) {}
