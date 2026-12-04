package com.propertyhub.listing.api;

/** Moderator decisions on a listing (REQ-002). */
public enum ListingDecisionType {
  /** PENDING_REVIEW → ACTIVE, published now, expires after the city's listing_expiry_days. */
  APPROVE,
  /** PENDING_REVIEW → REJECTED; reason and note are shown to the poster. */
  REJECT,
  /** ACTIVE/PAUSED → SUSPENDED. */
  SUSPEND,
  /** SUSPENDED → the status before the suspension, or EXPIRED when expires_at has passed. */
  REINSTATE
}
