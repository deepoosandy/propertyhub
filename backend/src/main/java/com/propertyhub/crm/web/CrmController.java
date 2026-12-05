package com.propertyhub.crm.web;

import com.propertyhub.crm.application.CrmAccess;
import com.propertyhub.crm.application.CrmDashboardService;
import com.propertyhub.crm.application.CrmViews.ActivityView;
import com.propertyhub.crm.application.CrmViews.DashboardView;
import com.propertyhub.crm.application.CrmViews.FollowUpView;
import com.propertyhub.crm.application.CrmViews.LeadDetailView;
import com.propertyhub.crm.application.CrmViews.LeadView;
import com.propertyhub.crm.application.CrmViews.SiteVisitView;
import com.propertyhub.crm.application.FollowUpService;
import com.propertyhub.crm.application.LeadCommands;
import com.propertyhub.crm.application.LeadService;
import com.propertyhub.crm.application.SiteVisitService;
import com.propertyhub.crm.domain.LeadSearch;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.web.CrmBodies.ActivityInput;
import com.propertyhub.crm.web.CrmBodies.FollowUpInput;
import com.propertyhub.crm.web.CrmBodies.FollowUpUpdate;
import com.propertyhub.crm.web.CrmBodies.LeadInput;
import com.propertyhub.crm.web.CrmBodies.LeadUpdate;
import com.propertyhub.crm.web.CrmBodies.RequirementBody;
import com.propertyhub.crm.web.CrmBodies.SiteVisitInput;
import com.propertyhub.crm.web.CrmBodies.SiteVisitUpdate;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Broker CRM (REQ-003). Every endpoint first passes {@link CrmAccess} (entitled, VERIFIED broker);
 * the services then only touch the broker's own leads.
 */
@RestController
public class CrmController {

  private static final String BASE = ApiPaths.BASE + "/crm";
  private static final String ULID = CrmBodies.ULID;

  private final CrmAccess access;
  private final LeadService leads;
  private final FollowUpService followUps;
  private final SiteVisitService visits;
  private final CrmDashboardService dashboard;

  public CrmController(
      CrmAccess access,
      LeadService leads,
      FollowUpService followUps,
      SiteVisitService visits,
      CrmDashboardService dashboard) {
    this.access = access;
    this.leads = leads;
    this.followUps = followUps;
    this.visits = visits;
    this.dashboard = dashboard;
  }

  @GetMapping(BASE + "/leads")
  public PageResponse<LeadView> list(
      CurrentUser user,
      @RequestParam(required = false) LeadStage stage,
      @RequestParam(required = false) LeadSource source,
      @RequestParam(required = false) @Size(max = 100) String city,
      @RequestParam(required = false) @Size(max = 100) String q,
      @RequestParam(required = false) LeadSearch.Due followUpDue,
      @RequestParam(defaultValue = "false") boolean archived,
      @RequestParam(defaultValue = "NEXT_FOLLOW_UP") LeadSearch.Sort sort,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    long brokerId = access.requireBroker(user);
    return leads.list(
        brokerId,
        new LeadCommands.ListQuery(
            stage, source, city, q, followUpDue, archived, sort, page, size));
  }

  @PostMapping(BASE + "/leads")
  @ResponseStatus(HttpStatus.CREATED)
  public LeadView create(CurrentUser user, @Valid @RequestBody LeadInput body) {
    long brokerId = access.requireBroker(user);
    return leads.create(
        brokerId,
        new LeadCommands.NewLead(
            body.contactName(),
            body.contactPhone(),
            body.contactEmail(),
            body.source() == null ? LeadSource.MANUAL : LeadSource.valueOf(body.source()),
            body.city(),
            requirement(body.requirement()),
            body.notes(),
            body.interestedPropertyIds()));
  }

  @GetMapping(BASE + "/leads/{publicId}")
  public LeadDetailView get(
      CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    return leads.get(access.requireBroker(user), publicId);
  }

  @PatchMapping(BASE + "/leads/{publicId}")
  public LeadView update(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody LeadUpdate body) {
    long brokerId = access.requireBroker(user);
    return leads.update(
        brokerId,
        publicId,
        new LeadCommands.Changes(
            body.version(),
            body.stage(),
            body.lostReason(),
            body.lostNote(),
            body.contactName(),
            body.contactPhone(),
            body.contactEmail(),
            body.city(),
            requirement(body.requirement()),
            body.notes(),
            body.interestedPropertyIds()));
  }

  @PostMapping(BASE + "/leads/{publicId}/archive")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void archive(CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    leads.archive(access.requireBroker(user), publicId);
  }

  @PostMapping(BASE + "/leads/{publicId}/unarchive")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void unarchive(CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    leads.unarchive(access.requireBroker(user), publicId);
  }

  @GetMapping(BASE + "/leads/{publicId}/activities")
  public PageResponse<ActivityView> activities(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return leads.activities(access.requireBroker(user), publicId, page, size);
  }

  @PostMapping(BASE + "/leads/{publicId}/activities")
  @ResponseStatus(HttpStatus.CREATED)
  public ActivityView addActivity(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody ActivityInput body) {
    long brokerId = access.requireBroker(user);
    return leads.addActivity(brokerId, publicId, body.type(), body.body());
  }

  @PostMapping(BASE + "/leads/{publicId}/follow-ups")
  @ResponseStatus(HttpStatus.CREATED)
  public FollowUpView createFollowUp(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody FollowUpInput body) {
    long brokerId = access.requireBroker(user);
    return followUps.create(brokerId, publicId, body.dueAt(), body.note());
  }

  @PatchMapping(BASE + "/follow-ups/{publicId}")
  public FollowUpView updateFollowUp(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody FollowUpUpdate body) {
    long brokerId = access.requireBroker(user);
    return followUps.update(brokerId, publicId, body.status(), body.dueAt(), body.note());
  }

  @PostMapping(BASE + "/leads/{publicId}/site-visits")
  @ResponseStatus(HttpStatus.CREATED)
  public SiteVisitView scheduleVisit(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody SiteVisitInput body) {
    long brokerId = access.requireBroker(user);
    return visits.schedule(brokerId, publicId, body.scheduledAt(), body.propertyId(), body.note());
  }

  @GetMapping(BASE + "/site-visits")
  public List<SiteVisitView> visitRange(
      CurrentUser user, @RequestParam Instant from, @RequestParam Instant to) {
    return visits.range(access.requireBroker(user), from, to);
  }

  @PatchMapping(BASE + "/site-visits/{publicId}")
  public SiteVisitView updateVisit(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody SiteVisitUpdate body) {
    long brokerId = access.requireBroker(user);
    return visits.update(
        brokerId,
        publicId,
        body.status(),
        body.scheduledAt(),
        body.outcomeNote(),
        body.feedbackRating());
  }

  @GetMapping(BASE + "/dashboard")
  public DashboardView dashboard(CurrentUser user) {
    return dashboard.dashboard(access.requireBroker(user));
  }

  private static com.propertyhub.crm.application.CrmViews.Requirement requirement(
      RequirementBody body) {
    return body == null ? null : body.toRequirement();
  }
}
