package com.propertyhub.crm.application;

import com.propertyhub.crm.application.CrmViews.Requirement;
import com.propertyhub.crm.domain.LeadSearch;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import java.util.List;

/** Inputs of the lead use cases (validated at the web edge). */
public final class LeadCommands {

  private LeadCommands() {}

  /** Lead list filters; null = no filter. {@code city} is a city slug. */
  public record ListQuery(
      LeadStage stage,
      LeadSource source,
      String city,
      String q,
      LeadSearch.Due due,
      boolean archived,
      LeadSearch.Sort sort,
      int page,
      int size) {}

  /** Manual lead (REQ-003 r2). {@code interestedPropertyIds} are listing public ids. */
  public record NewLead(
      String contactName,
      String contactPhone,
      String contactEmail,
      LeadSource source,
      String city,
      Requirement requirement,
      String notes,
      List<String> interestedPropertyIds) {}

  /**
   * Partial update: null = unchanged. {@code version} must match the lead's current version. {@code
   * lostReason}/{@code lostNote} only with {@code stage} LOST.
   */
  public record Changes(
      int version,
      LeadStage stage,
      String lostReason,
      String lostNote,
      String contactName,
      String contactPhone,
      String contactEmail,
      String city,
      Requirement requirement,
      String notes,
      List<String> interestedPropertyIds) {}
}
