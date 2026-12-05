package com.propertyhub.crm.application;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.propertyhub.listing.api.ListingSummaryViews.CityView;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Response shapes of the CRM pipeline (contract {@code Lead}, {@code FollowUp}, ...). */
public final class CrmViews {

  private CrmViews() {}

  /** Contract {@code LeadRequirement}; enum values as their contract names. */
  public record Requirement(
      String transactionType,
      List<String> propertyTypes,
      Long budgetMin,
      Long budgetMax,
      List<String> localities,
      List<Integer> bedrooms) {

    /** JSON column form (null/empty parts left out); null when nothing is set. */
    public Map<String, Object> toMap() {
      Map<String, Object> m = new LinkedHashMap<>();
      put(m, "transactionType", transactionType);
      put(m, "propertyTypes", propertyTypes);
      put(m, "budgetMin", budgetMin);
      put(m, "budgetMax", budgetMax);
      put(m, "localities", localities);
      put(m, "bedrooms", bedrooms);
      return m.isEmpty() ? null : m;
    }

    public static Requirement fromMap(Map<String, Object> m) {
      if (m == null || m.isEmpty()) {
        return null;
      }
      return new Requirement(
          (String) m.get("transactionType"),
          strings(m.get("propertyTypes")),
          number(m.get("budgetMin")),
          number(m.get("budgetMax")),
          strings(m.get("localities")),
          ints(m.get("bedrooms")));
    }

    private static void put(Map<String, Object> m, String key, Object value) {
      if (value != null && !(value instanceof List<?> l && l.isEmpty())) {
        m.put(key, value);
      }
    }

    private static Long number(Object o) {
      return o instanceof Number n ? n.longValue() : null;
    }

    private static List<String> strings(Object o) {
      if (!(o instanceof List<?> l)) {
        return null;
      }
      List<String> out = new ArrayList<>();
      l.forEach(x -> out.add(String.valueOf(x)));
      return out;
    }

    private static List<Integer> ints(Object o) {
      if (!(o instanceof List<?> l)) {
        return null;
      }
      List<Integer> out = new ArrayList<>();
      l.forEach(x -> out.add(((Number) x).intValue()));
      return out;
    }
  }

  /** Contract {@code Lead}. {@code city} is null only if the city record is gone. */
  public record LeadView(
      String id,
      String contactName,
      String contactPhone,
      String contactEmail,
      String source,
      String stage,
      String lostReason,
      String lostNote,
      String notes,
      CityView city,
      Requirement requirement,
      List<PropertySummaryView> interestedProperties,
      Instant nextFollowUpAt,
      Instant lastActivityAt,
      Instant createdAt,
      boolean archived,
      int version) {}

  /** Contract {@code LeadDetail}: the lead plus its history. */
  public record LeadDetailView(
      @JsonUnwrapped LeadView lead,
      List<EnquiryView> enquiries,
      List<ActivityView> activities,
      List<FollowUpView> followUps,
      List<SiteVisitView> siteVisits) {}

  /**
   * Contract {@code LeadActivity}. Stage fields for STAGE_CHANGE; {@code enquiryId}, {@code
   * followUpId}, {@code siteVisitId} link the entry to its source.
   */
  public record ActivityView(
      String id,
      String type,
      String body,
      Instant createdAt,
      String fromStage,
      String toStage,
      String lostReason,
      String enquiryId,
      String followUpId,
      String siteVisitId) {}

  /** Contract {@code FollowUp}. */
  public record FollowUpView(
      String id,
      String leadId,
      String leadName,
      Instant dueAt,
      String note,
      String outcomeNote,
      String status,
      Instant completedAt,
      Instant createdAt) {}

  /** Contract {@code SiteVisit}; {@code property} null for an off-platform or deleted listing. */
  public record SiteVisitView(
      String id,
      String leadId,
      String leadName,
      String leadPhone,
      PropertySummaryView property,
      Instant scheduledAt,
      String status,
      String note,
      String outcomeNote,
      Integer feedbackRating,
      Instant createdAt) {}

  /** Contract {@code CrmDashboard}. {@code stageCounts} has every stage (0 when none). */
  public record DashboardView(
      long newLeads,
      long followUpsDueToday,
      long overdueFollowUps,
      long visitsToday,
      long visitsThisWeek,
      long activeListings,
      Map<String, Long> stageCounts) {}
}
