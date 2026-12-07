package com.propertyhub.subscription.api;

/**
 * Feature entitlements: the one place that decides access to paid features and plan limits (REQ-003
 * rule 1, REQ-005). The CRM is open to every VERIFIED broker; limits come from the user's effective
 * plan.
 */
public interface EntitlementApi {

  /** CRM access of a user (internal id). */
  CrmEntitlement crmEntitlement(long userId);

  default boolean hasCrmAccess(long userId) {
    return crmEntitlement(userId).granted();
  }

  /**
   * The effective plan of a user (internal id): a paid PLAN running now (limits frozen at
   * purchase); else OWNER_FREE without a VERIFIED broker profile (plus one listing slot per running
   * extra-listing add-on), BROKER_PRO for a VERIFIED broker while the launch offer runs, else
   * BROKER_STARTER. Free plans are read live, so an admin edit applies at once.
   */
  PlanEntitlements effectivePlan(long userId);
}
