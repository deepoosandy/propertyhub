package com.propertyhub.subscription.domain;

/** Stable Problem {@code code}s of the subscription module. */
public final class SubscriptionErrors {

  public static final String PLAN_NOT_FOUND = "PLAN_NOT_FOUND";
  public static final String VERSION_CONFLICT = "VERSION_CONFLICT";
  public static final String PLAN_NOT_AVAILABLE = "PLAN_NOT_AVAILABLE";
  public static final String PLAN_NOT_PURCHASABLE = "PLAN_NOT_PURCHASABLE";
  public static final String LISTING_NOT_FOUND = "LISTING_NOT_FOUND";
  public static final String LISTING_NOT_ACTIVE = "LISTING_NOT_ACTIVE";
  public static final String PAYMENT_NOT_FOUND = "PAYMENT_NOT_FOUND";
  public static final String PAYMENT_SIGNATURE_INVALID = "PAYMENT_SIGNATURE_INVALID";
  public static final String PAYMENT_GATEWAY_UNAVAILABLE = "PAYMENT_GATEWAY_UNAVAILABLE";
  public static final String WEBHOOK_SIGNATURE_INVALID = "WEBHOOK_SIGNATURE_INVALID";
  public static final String FEATURED_LIMIT_REACHED = "FEATURED_LIMIT_REACHED";
  public static final String ALREADY_FEATURED = "ALREADY_FEATURED";

  private SubscriptionErrors() {}
}
