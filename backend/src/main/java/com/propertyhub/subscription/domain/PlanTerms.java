package com.propertyhub.subscription.domain;

/** The admin-editable part of a plan (REQ-005 r1); {@code null} limit = unlimited. */
public record PlanTerms(
    String name,
    long pricePaise,
    int quarterlyDiscountPct,
    int yearlyDiscountPct,
    Integer maxActiveListings,
    Integer maxOperatingCities,
    Integer maxOpenLeads,
    boolean crmEnabled,
    boolean smsReminders,
    boolean dailySummarySms,
    int featuredPerMonth,
    boolean priorityReview,
    boolean active) {}
