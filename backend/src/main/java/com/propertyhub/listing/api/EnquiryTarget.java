package com.propertyhub.listing.api;

/**
 * An ACTIVE listing someone may enquire about. {@code id}, {@code posterUserId} and {@code cityId}
 * are internal ids: store them, never expose them.
 */
public record EnquiryTarget(
    Long id, String publicId, Long posterUserId, String title, Long cityId) {}
