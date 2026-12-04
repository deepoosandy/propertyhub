package com.propertyhub.listing.api;

/**
 * Outcome of a moderator decision. {@code id} is internal (audit reference), never exposed; {@code
 * status} is the listing's new PropertyStatus name.
 */
public record ModeratedListing(Long id, String publicId, String status) {}
