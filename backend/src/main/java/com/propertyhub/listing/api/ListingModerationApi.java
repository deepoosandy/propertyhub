package com.propertyhub.listing.api;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.shared.web.PageResponse;

/**
 * Moderator use cases on listings, for the moderation module (REQ-002). The listing module owns the
 * state machine. Errors: 404 {@code LISTING_NOT_FOUND}, 403 {@code SELF_MODERATION_NOT_ALLOWED}
 * (moderator is the poster), 409 {@code VERSION_CONFLICT} (stale {@code expectedVersion} or
 * concurrent change), 409 {@code INVALID_STATUS_TRANSITION}.
 */
public interface ListingModerationApi {

  /**
   * Review queue, oldest submitted first.
   *
   * @param status a PropertyStatus name, null = PENDING_REVIEW; unknown or DRAFT → 400
   * @param citySlug optional active city; an unknown city gives an empty page
   */
  PageResponse<PropertySummaryView> reviewQueue(String status, String citySlug, int page, int size);

  ModeratedListing decide(ListingDecision decision);
}
