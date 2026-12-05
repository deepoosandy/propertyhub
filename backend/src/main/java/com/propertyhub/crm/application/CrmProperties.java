package com.propertyhub.crm.application;

import com.propertyhub.shared.security.RateLimitRule;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * CRM settings (application.yml {@code app.crm}). {@code enquiryRepeatWindow}: the same buyer phone
 * may enquire about the same listing once per window (REQ-003, 24 h).
 */
@Validated
@ConfigurationProperties("app.crm")
public record CrmProperties(@NotNull Duration enquiryRepeatWindow, @NotNull RateLimits rateLimit) {

  public record RateLimits(
      @NotNull RateLimitRule enquiryPerIp, @NotNull RateLimitRule enquiryPerPhone) {}
}
