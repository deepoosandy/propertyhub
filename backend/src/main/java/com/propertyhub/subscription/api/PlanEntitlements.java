package com.propertyhub.subscription.api;

import java.time.Instant;

/**
 * The limits and flags of a user's effective plan (REQ-005). A {@code null} limit means unlimited.
 *
 * @param planCode e.g. {@code OWNER_FREE}, {@code BROKER_STARTER}, {@code BROKER_PRO}
 * @param source why the user is on this plan
 * @param endsAt when the plan stops applying (paid plan or launch offer end); null when open-ended
 */
public record PlanEntitlements(
    String planCode,
    Source source,
    Instant endsAt,
    Integer maxActiveListings,
    Integer maxOperatingCities,
    Integer maxOpenLeads,
    boolean crmEnabled,
    boolean smsReminders,
    boolean dailySummarySms,
    int featuredPerMonth,
    boolean priorityReview) {

  public enum Source {
    /** OWNER_FREE or BROKER_STARTER. */
    FREE,
    /** BROKER_PRO given free while the launch offer runs (REQ-005 r2). */
    LAUNCH_OFFER,
    /** A bought plan that is running now (REQ-005 r7). */
    PAID
  }

  /** True when {@code current} items leave room for one more under {@code limit}. */
  public static boolean allowsOneMore(Integer limit, long current) {
    return limit == null || current < limit;
  }
}
