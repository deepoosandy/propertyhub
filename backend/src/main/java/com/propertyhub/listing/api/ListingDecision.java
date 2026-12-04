package com.propertyhub.listing.api;

/**
 * A moderator decision on a listing.
 *
 * @param moderatorUserId internal id of the deciding moderator/admin (no self-moderation)
 * @param reasonCode already validated by the caller; stored on REJECT
 * @param expectedVersion optional optimistic-lock check against the listing's {@code version}
 */
public record ListingDecision(
    String publicId,
    Long moderatorUserId,
    ListingDecisionType type,
    String reasonCode,
    String note,
    Integer expectedVersion) {}
