package com.propertyhub.crm.application;

import com.propertyhub.crm.application.CrmViews.DashboardView;
import com.propertyhub.crm.domain.LeadCounts;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.crm.domain.VisitCounts;
import com.propertyhub.listing.api.ListingLookupApi;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Broker home counts in {@code app.crm.time-zone}: follow-up counts use the same rules as the lead
 * list's {@code due} filter (so a tile and its filtered list agree); visits exclude CANCELLED; the
 * week is Monday to Sunday. Four statements whatever the data size.
 */
@Service
public class CrmDashboardService {

  private final LeadRepository leads;
  private final SiteVisitRepository visits;
  private final ListingLookupApi listings;
  private final CrmProperties props;
  private final Clock clock;

  public CrmDashboardService(
      LeadRepository leads,
      SiteVisitRepository visits,
      ListingLookupApi listings,
      CrmProperties props,
      Clock clock) {
    this.leads = leads;
    this.visits = visits;
    this.listings = listings;
    this.props = props;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public DashboardView dashboard(long brokerId) {
    ZoneId zone = props.timeZone();
    Instant now = clock.instant();
    LocalDate today = now.atZone(zone).toLocalDate();
    Instant dayStart = today.atStartOfDay(zone).toInstant();
    Instant dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant();
    LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    Instant weekStart = monday.atStartOfDay(zone).toInstant();
    Instant weekEnd = monday.plusDays(7).atStartOfDay(zone).toInstant();

    LeadCounts counts =
        leads.countForDashboard(brokerId, now, dayEnd, now.minus(props.newLeadWindow()));
    VisitCounts visitCounts =
        visits.countForDashboard(brokerId, dayStart, dayEnd, weekStart, weekEnd);
    Map<String, Long> stages = new LinkedHashMap<>();
    for (LeadStage stage : LeadStage.values()) {
      stages.put(stage.name(), 0L);
    }
    for (Object[] row : leads.countByStage(brokerId)) {
      stages.put(((LeadStage) row[0]).name(), ((Number) row[1]).longValue());
    }
    return new DashboardView(
        counts.newLeads(),
        counts.followUpsDueToday(),
        counts.overdueFollowUps(),
        visitCounts.today(),
        visitCounts.thisWeek(),
        listings.countActiveByPoster(brokerId),
        stages);
  }
}
