package com.propertyhub.listing.application;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Listing settings (application.yml {@code app.listing}). {@code ownerFreeActiveLimit}: listings an
 * OWNER may have in PENDING_REVIEW/ACTIVE/PAUSED without a paid plan (REQ-002 rule 3).
 */
@Validated
@ConfigurationProperties("app.listing")
public record ListingProperties(@Min(0) int ownerFreeActiveLimit) {}
