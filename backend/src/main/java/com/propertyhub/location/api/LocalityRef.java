package com.propertyhub.location.api;

/** Locality reference for other modules. {@code id}/{@code cityId} are internal; never expose. */
public record LocalityRef(
    Long id,
    String publicId,
    Long cityId,
    String slug,
    String name,
    String pincode,
    boolean active) {}
