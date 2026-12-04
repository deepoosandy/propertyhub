package com.propertyhub.location.api;

/**
 * City reference for other modules. {@code id} is internal (store it as {@code cityId}); never
 * expose it in APIs, use {@code publicId}/{@code slug} instead.
 */
public record CityRef(Long id, String publicId, String slug, String name, boolean active) {}
