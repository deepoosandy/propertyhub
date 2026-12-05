package com.propertyhub.crm.application;

import com.propertyhub.shared.security.RateLimitRule;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

/**
 * CRM settings (application.yml {@code app.crm}). {@code enquiryRepeatWindow}: the same buyer phone
 * may enquire about the same listing once per window (REQ-003, 24 h). {@code timeZone}: the local
 * day of "today", the dashboard week (Mon-Sun) and the 08:00 summary. {@code lostReasons}: codes
 * accepted for LOST (REQ-003 r6), configuration only: startup fails without them. {@code
 * newLeadWindow}: "new leads" on the dashboard. {@code maxVisitRange}: longest calendar range.
 */
@Validated
@ConfigurationProperties("app.crm")
public record CrmProperties(
    @NotNull Duration enquiryRepeatWindow,
    @NotNull RateLimits rateLimit,
    ZoneId timeZone,
    @NotEmpty List<@NotBlank String> lostReasons,
    Duration newLeadWindow,
    Duration maxVisitRange) {

  @ConstructorBinding
  public CrmProperties {
    timeZone = timeZone == null ? ZoneId.of("Asia/Kolkata") : timeZone;
    lostReasons = lostReasons == null ? null : List.copyOf(lostReasons);
    newLeadWindow = newLeadWindow == null ? Duration.ofDays(7) : newLeadWindow;
    maxVisitRange = maxVisitRange == null ? Duration.ofDays(62) : maxVisitRange;
  }

  public record RateLimits(
      @NotNull RateLimitRule enquiryPerIp, @NotNull RateLimitRule enquiryPerPhone) {}
}
