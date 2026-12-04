package com.propertyhub.listing.domain;

/** Poster status actions of POST /properties/{publicId}/status. */
public enum StatusAction {
  PAUSE,
  RESUME,
  MARK_SOLD,
  MARK_RENTED,
  RENEW
}
