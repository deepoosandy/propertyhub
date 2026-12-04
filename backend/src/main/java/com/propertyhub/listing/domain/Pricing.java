package com.propertyhub.listing.domain;

/** Price fields (rupees): editing only these keeps a live listing live (REQ-002 rule 4). */
public record Pricing(
    long price, boolean priceNegotiable, Long maintenanceMonthly, Long securityDeposit) {}
