package com.propertyhub.subscription.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.propertyhub.subscription.domain.PlanTerms;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Contract PlanUpdate: full replacement of a plan's editable fields; absent limit = unlimited. */
public record PlanUpdateBody(
    @NotBlank @Size(max = 60) String name,
    @NotNull @Min(0) Long pricePaise,
    @NotNull @Min(0) @Max(90) Integer quarterlyDiscountPct,
    @NotNull @Min(0) @Max(90) Integer yearlyDiscountPct,
    @Min(0) Integer maxActiveListings,
    @Min(0) Integer maxOperatingCities,
    @Min(0) Integer maxOpenLeads,
    @NotNull Boolean crmEnabled,
    @NotNull Boolean smsReminders,
    @NotNull Boolean dailySummarySms,
    @NotNull @Min(0) Integer featuredPerMonth,
    @NotNull Boolean priorityReview,
    @JsonProperty("isActive") @NotNull Boolean isActive,
    @NotNull @Min(0) Integer version) {

  PlanTerms toTerms() {
    return new PlanTerms(
        name.strip(),
        pricePaise,
        quarterlyDiscountPct,
        yearlyDiscountPct,
        maxActiveListings,
        maxOperatingCities,
        maxOpenLeads,
        crmEnabled,
        smsReminders,
        dailySummarySms,
        featuredPerMonth,
        priorityReview,
        isActive);
  }
}
