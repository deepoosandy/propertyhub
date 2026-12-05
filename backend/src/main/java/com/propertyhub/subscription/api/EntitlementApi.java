package com.propertyhub.subscription.api;

/**
 * Feature entitlements: the one place that decides access to paid features, so plans can restrict
 * them later (REQ-003 rule 1). During launch the CRM is free for every VERIFIED broker.
 */
public interface EntitlementApi {

  /** CRM access of a user (internal id). */
  CrmEntitlement crmEntitlement(long userId);

  default boolean hasCrmAccess(long userId) {
    return crmEntitlement(userId).granted();
  }
}
