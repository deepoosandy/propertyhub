package com.propertyhub.support;

import com.propertyhub.subscription.api.PlanEntitlements;

/** Effective plans for unit tests (REQ-005 starting values). */
public final class TestPlans {

  public static PlanEntitlements starter() {
    return plan("BROKER_STARTER", 5, 50, false, false);
  }

  public static PlanEntitlements pro() {
    return plan("BROKER_PRO", 25, null, true, true);
  }

  public static PlanEntitlements plan(
      String code,
      Integer maxActiveListings,
      Integer maxOpenLeads,
      boolean smsReminders,
      boolean dailySummarySms) {
    return new PlanEntitlements(
        code,
        PlanEntitlements.Source.FREE,
        null,
        maxActiveListings,
        null,
        maxOpenLeads,
        true,
        smsReminders,
        dailySummarySms,
        0,
        false);
  }

  private TestPlans() {}
}
