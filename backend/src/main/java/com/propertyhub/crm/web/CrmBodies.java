package com.propertyhub.crm.web;

import com.propertyhub.crm.application.CrmViews.Requirement;
import com.propertyhub.crm.domain.ActivityType;
import com.propertyhub.crm.domain.FollowUpStatus;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.domain.SiteVisitStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Request bodies of {@code /crm/*} (contract schemas of the same names). */
final class CrmBodies {

  static final String ULID = "^[0-9A-HJKMNP-TV-Z]{26}$";
  private static final String SLUG = "^[a-z0-9]+(-[a-z0-9]+)*$";
  private static final String NOT_BLANK = "(?s).*\\S.*";

  /** Sources a broker may give a hand-added lead; ENQUIRY leads come only from enquiries. */
  private static final String MANUAL_SOURCE = "^(MANUAL|REFERRAL|WALK_IN)$";

  private CrmBodies() {}

  /** Contract {@code LeadRequirement}. */
  record RequirementBody(
      @Pattern(regexp = "^(SALE|RENT)$") String transactionType,
      @Size(max = 10)
          List<
                  @NotNull
                  @Pattern(
                      regexp =
                          "^(APARTMENT|INDEPENDENT_HOUSE|VILLA|BUILDER_FLOOR|PLOT|SHOP|OFFICE"
                              + "|WAREHOUSE|SHOWROOM|AGRICULTURAL_LAND)$")
                  String>
              propertyTypes,
      @PositiveOrZero Long budgetMin,
      @PositiveOrZero Long budgetMax,
      @Size(max = 20) List<@NotBlank @Size(max = 100) String> localities,
      @Size(max = 10) List<@NotNull @Min(0) @Max(20) Integer> bedrooms) {

    Requirement toRequirement() {
      return new Requirement(
          transactionType, propertyTypes, budgetMin, budgetMax, localities, bedrooms);
    }
  }

  /** Contract {@code LeadInput}. */
  record LeadInput(
      @NotBlank @Size(max = 100) String contactName,
      @NotBlank @Size(max = 20) String contactPhone,
      @Email @Size(max = 254) String contactEmail,
      @Pattern(regexp = MANUAL_SOURCE, message = "must be MANUAL, REFERRAL or WALK_IN")
          String source,
      @NotBlank @Size(max = 100) @Pattern(regexp = SLUG) String city,
      @Valid RequirementBody requirement,
      @Size(max = 2000) String notes,
      @Size(max = 20) List<@NotNull @Pattern(regexp = ULID) String> interestedPropertyIds) {}

  /** Contract {@code LeadUpdate}. */
  record LeadUpdate(
      @NotNull Integer version,
      LeadStage stage,
      @Size(max = 64) String lostReason,
      @Size(max = 500) String lostNote,
      @Size(min = 1, max = 100) @Pattern(regexp = NOT_BLANK, message = "must not be blank")
          String contactName,
      @Size(max = 20) String contactPhone,
      @Email @Size(max = 254) String contactEmail,
      @Size(max = 100) @Pattern(regexp = SLUG) String city,
      @Valid RequirementBody requirement,
      @Size(max = 2000) String notes,
      @Size(max = 20) List<@NotNull @Pattern(regexp = ULID) String> interestedPropertyIds) {}

  /** Contract {@code LeadActivityInput}. */
  record ActivityInput(@NotNull ActivityType type, @Size(max = 2000) String body) {}

  /** Contract {@code FollowUpInput}. */
  record FollowUpInput(@NotNull Instant dueAt, @Size(max = 500) String note) {}

  /** Contract {@code FollowUpUpdate}. */
  record FollowUpUpdate(FollowUpStatus status, Instant dueAt, @Size(max = 1000) String note) {}

  /** Contract {@code SiteVisitInput}. */
  record SiteVisitInput(
      @NotNull Instant scheduledAt,
      @Pattern(regexp = ULID) String propertyId,
      @Size(max = 500) String note) {}

  /** Contract {@code SiteVisitUpdate}. */
  record SiteVisitUpdate(
      SiteVisitStatus status,
      Instant scheduledAt,
      @Size(max = 1000) String outcomeNote,
      @Min(1) @Max(5) Integer feedbackRating) {}
}
