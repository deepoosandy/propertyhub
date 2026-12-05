package com.propertyhub.listing.api;

/**
 * A not-deleted listing as other modules may check it. {@code id} and {@code posterUserId} are
 * internal ids: store them, never expose them.
 */
public record ListingRef(Long id, String publicId, Long posterUserId, boolean active) {}
