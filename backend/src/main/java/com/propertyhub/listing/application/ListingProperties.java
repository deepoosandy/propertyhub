package com.propertyhub.listing.application;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Listing settings (application.yml {@code app.listing}). {@code shortlistMax}: listings one user
 * may keep in the shortlist (env {@code LISTING_SHORTLIST_MAX}). The active-listing limit comes
 * from the poster's plan (subscription, REQ-005).
 */
@Validated
@ConfigurationProperties("app.listing")
public record ListingProperties(@DefaultValue("500") @Min(1) int shortlistMax) {}
