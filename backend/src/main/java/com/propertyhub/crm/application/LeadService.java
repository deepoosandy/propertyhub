package com.propertyhub.crm.application;

import com.propertyhub.crm.application.CrmAssembler.LeadRef;
import com.propertyhub.crm.application.CrmViews.ActivityView;
import com.propertyhub.crm.application.CrmViews.LeadDetailView;
import com.propertyhub.crm.application.CrmViews.LeadView;
import com.propertyhub.crm.application.LeadCommands.Changes;
import com.propertyhub.crm.application.LeadCommands.ListQuery;
import com.propertyhub.crm.application.LeadCommands.NewLead;
import com.propertyhub.crm.domain.ActivityType;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.Enquiry;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.FollowUp;
import com.propertyhub.crm.domain.FollowUpRepository;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadSearch;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.domain.SiteVisit;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.GlobalExceptionHandler;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.subscription.api.PlanEntitlements;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The broker's leads (REQ-003): list, manual leads, edits and stage moves, archive, timeline. Every
 * method takes the entitled broker's internal id ({@link CrmAccess}) and only touches leads that
 * broker owns.
 */
@Service
public class LeadService {

  private static final Logger log = LoggerFactory.getLogger(LeadService.class);

  /** Timeline entries and enquiries embedded in the lead detail (newest first). */
  static final int DETAIL_ACTIVITIES = 20;

  static final int DETAIL_ENQUIRIES = 50;

  /** Lead detail shows at most this many follow-ups and site visits (latest first). */
  static final int DETAIL_FOLLOW_UPS = 50;

  static final int DETAIL_SITE_VISITS = 50;

  private final LeadRepository leads;
  private final LeadSearch search;
  private final LeadActivityRepository activities;
  private final EnquiryRepository enquiries;
  private final FollowUpRepository followUps;
  private final SiteVisitRepository visits;
  private final CrmSupport support;
  private final CrmAssembler assembler;
  private final IdentityApi identity;
  private final LocationApi locations;
  private final CrmPropertyRule propertyRule;
  private final NotificationApi notifications;
  private final EntitlementApi entitlements;
  private final CrmProperties props;
  private final Clock clock;

  public LeadService(
      LeadRepository leads,
      LeadSearch search,
      LeadActivityRepository activities,
      EnquiryRepository enquiries,
      FollowUpRepository followUps,
      SiteVisitRepository visits,
      CrmSupport support,
      CrmAssembler assembler,
      IdentityApi identity,
      LocationApi locations,
      CrmPropertyRule propertyRule,
      NotificationApi notifications,
      EntitlementApi entitlements,
      CrmProperties props,
      Clock clock) {
    this.leads = leads;
    this.search = search;
    this.activities = activities;
    this.enquiries = enquiries;
    this.followUps = followUps;
    this.visits = visits;
    this.support = support;
    this.assembler = assembler;
    this.identity = identity;
    this.locations = locations;
    this.propertyRule = propertyRule;
    this.notifications = notifications;
    this.entitlements = entitlements;
    this.props = props;
    this.clock = clock;
  }

  // ------------------------------------------------------------------ list

  @Transactional(readOnly = true)
  public PageResponse<LeadView> list(long brokerId, ListQuery query) {
    Long cityId = null;
    if (query.city() != null) {
      CityRef city = locations.findActiveCityBySlug(query.city()).orElse(null);
      if (city == null) {
        return new PageResponse<>(List.of(), query.page(), query.size(), 0, 0);
      }
      cityId = city.id();
    }
    Instant now = clock.instant();
    String q = query.q() == null ? null : query.q().strip();
    String nameLike = q == null || q.isEmpty() ? null : "%" + escapeLike(lower(q)) + "%";
    String phoneLike = null;
    if (q != null) {
      String digits = q.replaceAll("\\D", "");
      if (digits.length() > 10 && digits.startsWith("91")) {
        digits = digits.substring(digits.length() - 10);
      }
      phoneLike = digits.length() >= 3 ? "%" + digits + "%" : null;
    }
    Page<Lead> page =
        search.search(
            new LeadSearch.Criteria(
                brokerId,
                query.archived(),
                query.stage(),
                query.source(),
                cityId,
                nameLike,
                phoneLike,
                query.due(),
                now,
                endOfDay(now),
                query.sort() == null ? LeadSearch.Sort.NEXT_FOLLOW_UP : query.sort()),
            query.page(),
            query.size());
    List<LeadView> items = assembler.leads(page.getContent());
    return new PageResponse<>(
        items, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
  }

  // ------------------------------------------------------------------ create

  @Transactional
  public LeadView create(long brokerId, NewLead in) {
    Instant now = clock.instant();
    String phone = normalizePhone(in.contactPhone());
    CityRef city = servedCity(brokerId, in.city());
    if (in.source() == LeadSource.ENQUIRY) {
      throw new BadRequestException(
          GlobalExceptionHandler.VALIDATION_FAILED, "source must be MANUAL, REFERRAL or WALK_IN");
    }
    rejectDuplicate(brokerId, phone, null);
    requireLeadRoom(brokerId);
    Lead lead =
        Lead.manual(
            brokerId,
            city.id(),
            trimToNull(in.contactName()),
            phone,
            trimToNull(in.contactEmail()),
            in.source(),
            now);
    if (in.requirement() != null) {
      lead.setRequirement(in.requirement().toMap());
    }
    lead.setNotes(trimToNull(in.notes()));
    if (in.interestedPropertyIds() != null) {
      lead.setInterestedPropertyIds(
          propertyRule.resolve(brokerId, null, in.interestedPropertyIds()));
    }
    saveOrDuplicate(lead);
    log.info(
        "event=lead_created leadId={} source={} cityId={}",
        lead.getPublicId(),
        lead.getSource(),
        city.publicId());
    return assembler.lead(lead);
  }

  /**
   * REQ-005 r5: above the plan's open-lead limit the CRM takes no new manual leads (enquiry leads
   * still arrive, so no buyer is lost). Not serialised: two parallel creates may pass together.
   */
  private void requireLeadRoom(long brokerId) {
    Integer limit = entitlements.effectivePlan(brokerId).maxOpenLeads();
    if (limit != null && !PlanEntitlements.allowsOneMore(limit, leads.countOpen(brokerId))) {
      throw new ConflictException(
              CrmErrors.LEAD_LIMIT_REACHED,
              "Your plan allows "
                  + limit
                  + " open leads; close or archive some, or upgrade, to add more")
          .withProperty("limit", limit);
    }
  }

  // ------------------------------------------------------------------ read

  @Transactional(readOnly = true)
  public LeadDetailView get(long brokerId, String leadPublicId) {
    Lead lead = support.ownedLead(brokerId, leadPublicId);
    LeadRef ref = CrmAssembler.ref(lead);
    List<Enquiry> leadEnquiries =
        enquiries.findByLeadIdOrderByCreatedAtDescIdDesc(
            lead.getId(), PageRequest.of(0, DETAIL_ENQUIRIES));
    List<FollowUp> leadFollowUps =
        followUps.findByLeadIdOrderByDueAtDescIdDesc(
            lead.getId(), PageRequest.of(0, DETAIL_FOLLOW_UPS));
    List<SiteVisit> leadVisits =
        visits.findByLeadIdOrderByScheduledAtDescIdDesc(
            lead.getId(), PageRequest.of(0, DETAIL_SITE_VISITS));

    // One summary lookup for the interested, enquired and visited properties.
    LinkedHashSet<Long> propertyIds = new LinkedHashSet<>(lead.getInterestedPropertyIds());
    leadEnquiries.forEach(e -> propertyIds.add(e.getPropertyId()));
    leadVisits.stream()
        .map(SiteVisit::getPropertyId)
        .filter(Objects::nonNull)
        .forEach(propertyIds::add);
    Map<Long, PropertySummaryView> summaries = assembler.summaries(propertyIds);

    LeadView view = assembler.lead(lead);
    return new LeadDetailView(
        view,
        leadEnquiries.stream()
            .map(e ->
                EnquiryService.view(e, summaries.get(e.getPropertyId()), true, lead.getPublicId()))
            .toList(),
        activities
            .findByLeadIdOrderByCreatedAtDescIdDesc(
                lead.getId(), PageRequest.of(0, DETAIL_ACTIVITIES))
            .stream()
            .map(CrmAssembler::activity)
            .toList(),
        leadFollowUps.stream().map(f -> CrmAssembler.followUp(f, ref)).toList(),
        leadVisits.stream()
            .map(v ->
                CrmAssembler.visit(
                    v, ref, v.getPropertyId() == null ? null : summaries.get(v.getPropertyId())))
            .toList());
  }

  @Transactional(readOnly = true)
  public PageResponse<ActivityView> activities(
      long brokerId, String leadPublicId, int page, int size) {
    Lead lead = support.ownedLead(brokerId, leadPublicId);
    return PageResponse.of(
        activities.findByLeadId(
            lead.getId(),
            PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"))),
        CrmAssembler::activity);
  }

  // ------------------------------------------------------------------ update

  @Transactional
  public LeadView update(long brokerId, String leadPublicId, Changes in) {
    Lead lead = support.liveLead(brokerId, leadPublicId);
    if (in.version() != lead.getVersion()) {
      throw new ConflictException(
          CrmErrors.VERSION_CONFLICT,
          "The lead was changed by someone else; reload it and try again");
    }
    Instant now = clock.instant();
    if (in.stage() != LeadStage.LOST && (in.lostReason() != null || in.lostNote() != null)) {
      throw new BadRequestException(
          CrmErrors.INVALID_UPDATE, "lostReason and lostNote go with stage LOST");
    }
    if (in.contactPhone() != null) {
      String phone = normalizePhone(in.contactPhone());
      if (!phone.equals(lead.getContactPhone())) {
        rejectDuplicate(brokerId, phone, lead.getId());
        lead.changePhone(phone);
      }
    }
    if (in.city() != null) {
      lead.moveToCity(servedCity(brokerId, in.city()).id());
    }
    lead.updateContact(
        in.contactName() == null ? null : in.contactName().strip(), in.contactEmail());
    if (in.requirement() != null) {
      lead.setRequirement(in.requirement().toMap());
    }
    if (in.notes() != null) {
      lead.setNotes(in.notes().strip());
    }
    if (in.interestedPropertyIds() != null) {
      lead.setInterestedPropertyIds(
          propertyRule.resolve(brokerId, lead, in.interestedPropertyIds()));
    }
    if (in.stage() != null) {
      moveStage(brokerId, lead, in.stage(), in.lostReason(), trimToNull(in.lostNote()), now);
    }
    saveOrDuplicate(lead);
    return assembler.lead(lead);
  }

  private void moveStage(
      long brokerId, Lead lead, LeadStage to, String lostReason, String lostNote, Instant now) {
    if (to == LeadStage.LOST) {
      if (lostReason == null || lostReason.isBlank()) {
        throw new BadRequestException(
            CrmErrors.LOST_REASON_REQUIRED, "Choose why the lead was lost");
      }
      if (!props.lostReasons().contains(lostReason)) {
        throw new BadRequestException(
            CrmErrors.INVALID_LOST_REASON, "Unknown lost reason " + lostReason);
      }
    } else if (to == lead.getStage()) {
      return;
    }
    LeadStage from = lead.changeStage(to, lostReason, lostNote, now);
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("fromStage", from.name());
    metadata.put("toStage", to.name());
    if (lostReason != null) {
      metadata.put("lostReason", lostReason);
    }
    support.log(lead, brokerId, ActivityType.STAGE_CHANGE, lostNote, metadata, now);
    log.info("event=lead_stage_changed leadId={} from={} to={}", lead.getPublicId(), from, to);
  }

  // ------------------------------------------------------------------ archive

  /**
   * REQ-003 r7. Idempotent. Open follow-ups (and their reminders) and scheduled visits are
   * cancelled; the history stays.
   */
  @Transactional
  public void archive(long brokerId, String leadPublicId) {
    Lead lead = support.lockedLead(brokerId, leadPublicId);
    if (lead.isArchived()) {
      return;
    }
    Instant now = clock.instant();
    List<String> openFollowUps = followUps.findOpenPublicIds(lead.getId());
    followUps.cancelOpen(lead.getId(), now);
    visits.cancelScheduled(lead.getId(), now);
    for (String followUpId : openFollowUps) {
      notifications.cancelUpcoming(
          new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, followUpId));
    }
    lead.archive(now);
    leads.saveAndFlush(lead);
    log.info("event=lead_archived leadId={}", lead.getPublicId());
  }

  /** Idempotent; 409 LEAD_DUPLICATE when a live lead for the phone exists by now. */
  @Transactional
  public void unarchive(long brokerId, String leadPublicId) {
    Lead lead = support.lockedLead(brokerId, leadPublicId);
    if (!lead.isArchived()) {
      return;
    }
    rejectDuplicate(brokerId, lead.getContactPhone(), lead.getId());
    lead.unarchive();
    saveOrDuplicate(lead);
    log.info("event=lead_unarchived leadId={}", lead.getPublicId());
  }

  // ------------------------------------------------------------------ activities

  @Transactional
  public ActivityView addActivity(
      long brokerId, String leadPublicId, ActivityType type, String body) {
    if (!type.isManual()) {
      throw new BadRequestException(
          CrmErrors.ACTIVITY_TYPE_NOT_ALLOWED, "This activity type is written by the system");
    }
    String text = trimToNull(body);
    if (type == ActivityType.NOTE && text == null) {
      throw new BadRequestException(CrmErrors.ACTIVITY_BODY_REQUIRED, "A note needs text");
    }
    Lead lead = support.liveLead(brokerId, leadPublicId);
    Instant now = clock.instant();
    ActivityView view = CrmAssembler.activity(support.log(lead, brokerId, type, text, null, now));
    support.touch(lead, now);
    return view;
  }

  // ------------------------------------------------------------------ helpers

  private String normalizePhone(String raw) {
    return identity
        .normalizePhone(raw)
        .orElseThrow(
            () -> new BadRequestException(CrmErrors.INVALID_PHONE, "Phone number is not valid"));
  }

  /** An active city among the broker's operating cities (REQ-003 r8). */
  private CityRef servedCity(long brokerId, String slug) {
    CityRef city =
        locations
            .findActiveCityBySlug(slug)
            .orElseThrow(() -> new BadRequestException(CrmErrors.CITY_NOT_FOUND, "Unknown city"));
    if (!identity.findBrokerOperatingCityIds(brokerId).contains(city.id())) {
      throw new BadRequestException(
          CrmErrors.CITY_NOT_SERVED, "Pick one of the cities you operate in");
    }
    return city;
  }

  private void rejectDuplicate(long brokerId, String phone, Long exceptLeadId) {
    leads
        .findLive(brokerId, phone)
        .filter(other -> !other.getId().equals(exceptLeadId))
        .ifPresent(other -> {
          throw duplicate().withProperty("leadId", other.getPublicId());
        });
  }

  /** Flushes; a race on uk_leads_owner_active_phone becomes 409 LEAD_DUPLICATE. */
  private void saveOrDuplicate(Lead lead) {
    try {
      leads.saveAndFlush(lead);
    } catch (DataIntegrityViolationException e) {
      throw duplicate();
    }
  }

  private static ConflictException duplicate() {
    return new ConflictException(
        CrmErrors.LEAD_DUPLICATE, "You already have a lead for this number");
  }

  private Instant endOfDay(Instant now) {
    LocalDate today = now.atZone(props.timeZone()).toLocalDate();
    return today.plusDays(1).atStartOfDay(props.timeZone()).toInstant();
  }

  private static String lower(String s) {
    return s.toLowerCase(Locale.ROOT);
  }

  /** Escapes LIKE wildcards for LeadSearch's {@code escape '!'} (no backslash: MySQL literals). */
  static String escapeLike(String s) {
    return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  private static String trimToNull(String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }
}
