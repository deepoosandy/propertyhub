package com.propertyhub.listing.application;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Listing settings (application.yml {@code app.listing}). {@code ownerFreeActiveLimit}: listings an
 * OWNER may have in PENDING_REVIEW/ACTIVE/PAUSED without a paid plan (REQ-002 rule 3). {@code
 * shortlistMax}: listings one user may keep in the shortlist (env {@code LISTING_SHORTLIST_MAX}).
 */
@Validated
@ConfigurationProperties("app.listing")
public record ListingProperties(
    @Min(0) int ownerFreeActiveLimit, @DefaultValue("500") @Min(1) int shortlistMax) {}
