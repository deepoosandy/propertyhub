package com.propertyhub.subscription.api;

/** Plan quotas that other modules count for {@code GET /me/subscription}. */
public enum UsageMetric {
  /** Listings under review, active or paused (listing module). */
  ACTIVE_LISTINGS,
  /** CRM leads not WON/LOST and not archived (crm module). */
  OPEN_LEADS
}
