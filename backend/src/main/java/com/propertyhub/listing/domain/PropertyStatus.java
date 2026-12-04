package com.propertyhub.listing.domain;

/** Listing lifecycle (REQ-002); transitions live in Property. */
public enum PropertyStatus {
  DRAFT,
  PENDING_REVIEW,
  ACTIVE,
  PAUSED,
  REJECTED,
  SUSPENDED,
  SOLD,
  RENTED,
  EXPIRED
}
