package com.propertyhub.media.application;

import com.propertyhub.shared.security.RateLimitRule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * {@code app.media.*}: upload limits, variant widths, JPEG quality, storage root and public URL,
 * how many images are decoded at once (memory bound) and the per-user upload rate limit.
 */
@Validated
@ConfigurationProperties("app.media")
public record MediaProperties(
    @NotNull DataSize maxFileSize,
    @Positive long maxPixels,
    @DecimalMin("0.1") @DecimalMax("1.0") float jpegQuality,
    @NotNull @Valid Variants variants,
    @NotBlank String storageRoot,
    @NotBlank String publicBaseUrl,
    @Positive int maxConcurrentProcessing,
    @NotNull Duration processingWaitTimeout,
    @NotNull RateLimitRule uploadRateLimit) {

  /** Target widths in px; images narrower than a target are never upscaled. */
  public record Variants(@Positive int thumb, @Positive int card, @Positive int large) {}
}
