package com.propertyhub.listing.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Listing expiry job (application.yml {@code app.listing.expiry-job}): Spring cron ({@code "-"}
 * disables it) and rows per transaction.
 */
@Validated
@ConfigurationProperties("app.listing.expiry-job")
public record ListingExpiryProperties(String cron, @Min(1) @Max(5000) int batchSize) {}
