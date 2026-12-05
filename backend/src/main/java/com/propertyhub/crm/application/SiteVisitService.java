package com.propertyhub.crm.application;

import com.propertyhub.crm.application.CrmViews.SiteVisitView;
import com.propertyhub.crm.domain.ActivityType;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.domain.SiteVisit;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.crm.domain.SiteVisitStatus;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Site visits (REQ-003). Scheduling one moves a NEW or CONTACTED lead to SITE_VISIT_SCHEDULED (r5,
 * logged as a stage change); never backwards.
 */
@Service
public class SiteVisitService {

  private static final Logger log = LoggerFactory.getLogger(SiteVisitService.class);
  private static final Set<SiteVisitStatus> FINAL =
      Set.of(SiteVisitStatus.COMPLETED, SiteVisitStatus.CANCELLED, SiteVisitStatus.NO_SHOW);

  private final SiteVisitRepository visits;
  private final LeadRepository leads;
  private final CrmSupport support;
  private final CrmAssembler assembler;
  private final CrmPropertyRule propertyRule;
  private final CrmProperties props;
  private final Clock clock;

  public SiteVisitService(
      SiteVisitRepository visits,
      LeadRepository leads,
      CrmSupport support,
      CrmAssembler assembler,
      CrmPropertyRule propertyRule,
      CrmProperties props,
      Clock clock) {
    this.visits = visits;
    this.leads = leads;
    this.support = support;
    this.assembler = assembler;
    this.propertyRule = propertyRule;
    this.props = props;
    this.clock = clock;
  }

  /**
   * {@code propertyPublicId}: optional; one of the lead's interested properties or an ACTIVE
   * listing of the broker (400 PROPERTY_NOT_ALLOWED otherwise). Null = off-platform property.
   */
  @Transactional
  public SiteVisitView schedule(
      long brokerId,
      String leadPublicId,
      Instant scheduledAt,
      String propertyPublicId,
      String note) {
    Instant now = clock.instant();
    requireFuture(scheduledAt, now);
    Lead lead = support.liveLead(brokerId, leadPublicId);
    Long propertyId =
        propertyPublicId == null ? null : allowedProperty(brokerId, lead, propertyPublicId);
    SiteVisit visit =
        visits.save(
            new SiteVisit(lead.getId(), brokerId, propertyId, scheduledAt, trimToNull(note)));
    support.log(lead, brokerId, ActivityType.VISIT, visit.getNote(), meta(visit, "SCHEDULED"), now);
    LeadStage before = lead.getStage();
    if (lead.advanceForSiteVisit(now)) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("fromStage", before.name());
      m.put("toStage", lead.getStage().name());
      m.put("siteVisitId", visit.getPublicId());
      m.put("auto", true);
      support.log(lead, brokerId, ActivityType.STAGE_CHANGE, null, m, now);
      leads.saveAndFlush(lead);
      log.info(
          "event=lead_stage_changed leadId={} from={} to={} cause=site_visit",
          lead.getPublicId(),
          before,
          lead.getStage());
    }
    support.touch(lead, now);
    return assembler.visits(List.of(visit), id -> CrmAssembler.ref(lead)).getFirst();
  }

  /**
   * Close (COMPLETED with optional rating 1-5, CANCELLED, NO_SHOW) or reschedule. Only SCHEDULED
   * visits change (409 SITE_VISIT_CLOSED).
   */
  @Transactional
  public SiteVisitView update(
      long brokerId,
      String visitPublicId,
      SiteVisitStatus status,
      Instant scheduledAt,
      String outcomeNote,
      Integer feedbackRating) {
    if (status != null && scheduledAt != null) {
      throw new BadRequestException(
          CrmErrors.INVALID_UPDATE, "Send either status or scheduledAt, not both");
    }
    if (status == null && scheduledAt == null) {
      throw new BadRequestException(CrmErrors.INVALID_UPDATE, "Nothing to update");
    }
    if (status != null && !FINAL.contains(status)) {
      throw new BadRequestException(
          CrmErrors.INVALID_UPDATE, "status must be COMPLETED, CANCELLED or NO_SHOW");
    }
    if (feedbackRating != null && status != SiteVisitStatus.COMPLETED) {
      throw new BadRequestException(
          CrmErrors.INVALID_UPDATE, "feedbackRating goes with status COMPLETED");
    }
    SiteVisit visit =
        visits
            .findByPublicIdAndOwnerUserId(visitPublicId, brokerId)
            .orElseThrow(() ->
                new NotFoundException(CrmErrors.SITE_VISIT_NOT_FOUND, "Site visit not found"));
    if (!visit.isOpen()) {
      throw new ConflictException(CrmErrors.SITE_VISIT_CLOSED, "This site visit is already closed");
    }
    Lead lead = support.lockedLead(visit.getLeadId());
    Instant now = clock.instant();
    String text = trimToNull(outcomeNote);
    if (status != null) {
      visit.close(status, text, feedbackRating);
      support.log(lead, brokerId, ActivityType.VISIT, text, meta(visit, status.name()), now);
    } else {
      requireFuture(scheduledAt, now);
      visit.reschedule(scheduledAt);
      support.log(lead, brokerId, ActivityType.VISIT, null, meta(visit, "RESCHEDULED"), now);
    }
    visits.saveAndFlush(visit);
    support.touch(lead, now);
    return assembler.visits(List.of(visit), id -> CrmAssembler.ref(lead)).getFirst();
  }

  /** The broker's visits with {@code from <= scheduledAt < to}, earliest first (calendar). */
  @Transactional(readOnly = true)
  public List<SiteVisitView> range(long brokerId, Instant from, Instant to) {
    if (!to.isAfter(from) || Duration.between(from, to).compareTo(props.maxVisitRange()) > 0) {
      throw new BadRequestException(
          CrmErrors.INVALID_RANGE,
          "to must be after from and at most " + props.maxVisitRange().toDays() + " days later");
    }
    return assembler.visits(
        visits
            .findByOwnerUserIdAndScheduledAtGreaterThanEqualAndScheduledAtLessThanOrderByScheduledAtAscIdAsc(
                brokerId, from, to));
  }

  private Long allowedProperty(long brokerId, Lead lead, String propertyPublicId) {
    return propertyRule.resolveOne(brokerId, lead, propertyPublicId);
  }

  private static Map<String, Object> meta(SiteVisit visit, String action) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("siteVisitId", visit.getPublicId());
    m.put("action", action);
    m.put("scheduledAt", visit.getScheduledAt().toString());
    return m;
  }

  private static void requireFuture(Instant at, Instant now) {
    if (!at.isAfter(now)) {
      throw new BadRequestException(CrmErrors.TIME_IN_PAST, "Pick a time in the future");
    }
  }

  private static String trimToNull(String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }
}
