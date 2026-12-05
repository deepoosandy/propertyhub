package com.propertyhub.crm.application;

import com.propertyhub.crm.domain.ActivityType;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivity;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Lead lookups with the ownership rule, and timeline writes, shared by the CRM services. */
@Component
class CrmSupport {

  private final LeadRepository leads;
  private final LeadActivityRepository activities;

  CrmSupport(LeadRepository leads, LeadActivityRepository activities) {
    this.leads = leads;
    this.activities = activities;
  }

  /** The broker's lead (archived included); another broker's lead is "not found". */
  Lead ownedLead(long brokerId, String leadPublicId) {
    return leads
        .findByPublicIdAndOwnerUserId(leadPublicId, brokerId)
        .orElseThrow(() -> new NotFoundException(CrmErrors.LEAD_NOT_FOUND, "Lead not found"));
  }

  /** For writes: as {@link #ownedLead}, row-locked. */
  Lead lockedLead(long brokerId, String leadPublicId) {
    return leads
        .findOwnedForUpdate(leadPublicId, brokerId)
        .orElseThrow(() -> new NotFoundException(CrmErrors.LEAD_NOT_FOUND, "Lead not found"));
  }

  /** For writes: the lead by internal id, row-locked. */
  Lead lockedLead(Long leadId) {
    return leads
        .findByIdForUpdate(leadId)
        .orElseThrow(() -> new NotFoundException(CrmErrors.LEAD_NOT_FOUND, "Lead not found"));
  }

  /** For writes: as {@link #lockedLead}, and not archived (409 LEAD_ARCHIVED). */
  Lead liveLead(long brokerId, String leadPublicId) {
    Lead lead = lockedLead(brokerId, leadPublicId);
    if (lead.isArchived()) {
      throw new ConflictException(CrmErrors.LEAD_ARCHIVED, "This lead is archived");
    }
    return lead;
  }

  LeadActivity log(
      Lead lead,
      long actorUserId,
      ActivityType type,
      String body,
      Map<String, Object> metadata,
      Instant now) {
    return activities.save(LeadActivity.of(lead.getId(), actorUserId, type, body, metadata, now));
  }

  /** Last activity time without a version bump; call after the lead's own changes. */
  void touch(Lead lead, Instant now) {
    leads.touch(lead.getId(), now);
  }
}
