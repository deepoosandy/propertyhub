package com.propertyhub.subscription.domain;

/** Seeded plan codes the rules refer to (prices and limits stay in the plans table). */
public final class PlanCodes {

  public static final String OWNER_FREE = "OWNER_FREE";
  public static final String OWNER_EXTRA_LISTING = "OWNER_EXTRA_LISTING";
  public static final String OWNER_FEATURED = "OWNER_FEATURED";
  public static final String BROKER_STARTER = "BROKER_STARTER";
  public static final String BROKER_PRO = "BROKER_PRO";

  private PlanCodes() {}
}
