package com.propertyhub.crm.application;

import com.propertyhub.crm.application.CrmViews.ActivityView;
import com.propertyhub.crm.application.CrmViews.FollowUpView;
import com.propertyhub.crm.application.CrmViews.LeadView;
import com.propertyhub.crm.application.CrmViews.Requirement;
import com.propertyhub.crm.application.CrmViews.SiteVisitView;
import com.propertyhub.crm.domain.FollowUp;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivity;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.SiteVisit;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.listing.api.ListingSummaryViews.CityView;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Entity → view mapping with batched lookups (constant statements per page). */
@Component
class CrmAssembler {

  /** Lead fields shown next to a follow-up or visit. */
  record LeadRef(String publicId, String name, String phone) {}

  private final LeadRepository leads;
  private final ListingLookupApi listings;
  private final LocationApi locations;

  CrmAssembler(LeadRepository leads, ListingLookupApi listings, LocationApi locations) {
    this.leads = leads;
    this.listings = listings;
    this.locations = locations;
  }

  List<LeadView> leads(List<Lead> page) {
    Map<Long, CityView> cities =
        locations.findCitiesByIds(page.stream().map(Lead::getCityId).distinct().toList()).stream()
            .collect(Collectors.toMap(CityRef::id, CrmAssembler::city));
    Set<Long> propertyIds = new LinkedHashSet<>();
    page.forEach(l -> propertyIds.addAll(l.getInterestedPropertyIds()));
    Map<Long, PropertySummaryView> properties = summaries(propertyIds);
    return page.stream().map(l -> lead(l, cities.get(l.getCityId()), properties)).toList();
  }

  LeadView lead(Lead lead) {
    return leads(List.of(lead)).getFirst();
  }

  private static LeadView lead(Lead l, CityView city, Map<Long, PropertySummaryView> properties) {
    return new LeadView(
        l.getPublicId(),
        l.getContactName(),
        l.getContactPhone(),
        l.getContactEmail(),
        l.getSource().name(),
        l.getStage().name(),
        l.getLostReason(),
        l.getLostNote(),
        l.getNotes(),
        city,
        Requirement.fromMap(l.getRequirement()),
        l.getInterestedPropertyIds().stream()
            .map(properties::get)
            .filter(Objects::nonNull)
            .toList(),
        l.getNextFollowUpAt(),
        l.getLastActivityAt(),
        l.getCreatedAt(),
        l.isArchived(),
        l.getVersion());
  }

  private static CityView city(CityRef c) {
    return new CityView(c.publicId(), c.name(), c.slug(), c.stateName());
  }

  Map<Long, PropertySummaryView> summaries(Collection<Long> propertyIds) {
    return propertyIds.isEmpty() ? Map.of() : listings.findSummaries(propertyIds);
  }

  static ActivityView activity(LeadActivity a) {
    Map<String, Object> m = a.getMetadata() == null ? Map.of() : a.getMetadata();
    Function<String, String> s = k -> m.get(k) == null ? null : String.valueOf(m.get(k));
    return new ActivityView(
        a.getPublicId(),
        a.getType().name(),
        a.getBody(),
        a.getCreatedAt(),
        s.apply("fromStage"),
        s.apply("toStage"),
        s.apply("lostReason"),
        s.apply("enquiryId"),
        s.apply("followUpId"),
        s.apply("siteVisitId"));
  }

  static FollowUpView followUp(FollowUp f, LeadRef lead) {
    return new FollowUpView(
        f.getPublicId(),
        lead.publicId(),
        lead.name(),
        f.getDueAt(),
        f.getNote(),
        f.getOutcomeNote(),
        f.getStatus().name(),
        f.getCompletedAt(),
        f.getCreatedAt());
  }

  static LeadRef ref(Lead lead) {
    return new LeadRef(lead.getPublicId(), lead.getContactName(), lead.getContactPhone());
  }

  /** Visits of any leads: lead refs and property summaries in one query each. */
  List<SiteVisitView> visits(List<SiteVisit> visits) {
    Map<Long, LeadRef> refs = new HashMap<>();
    List<Long> leadIds = visits.stream().map(SiteVisit::getLeadId).distinct().toList();
    if (!leadIds.isEmpty()) {
      leads
          .findRefs(leadIds)
          .forEach(
              r -> refs.put((Long) r[0], new LeadRef((String) r[1], (String) r[2], (String) r[3])));
    }
    return visits(visits, refs::get);
  }

  List<SiteVisitView> visits(List<SiteVisit> visits, Function<Long, LeadRef> refs) {
    Map<Long, PropertySummaryView> properties =
        summaries(
            visits.stream()
                .map(SiteVisit::getPropertyId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());
    return visits.stream()
        .map(v ->
            visit(
                v,
                refs.apply(v.getLeadId()),
                v.getPropertyId() == null ? null : properties.get(v.getPropertyId())))
        .toList();
  }

  static SiteVisitView visit(SiteVisit v, LeadRef lead, PropertySummaryView property) {
    return new SiteVisitView(
        v.getPublicId(),
        lead.publicId(),
        lead.name(),
        lead.phone(),
        property,
        v.getScheduledAt(),
        v.getStatus().name(),
        v.getNote(),
        v.getOutcomeNote(),
        v.getFeedbackRating(),
        v.getCreatedAt());
  }
}
