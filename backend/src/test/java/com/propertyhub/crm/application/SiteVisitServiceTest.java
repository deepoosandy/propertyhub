package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.crm.domain.ActivityType;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivity;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.domain.SiteVisit;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.crm.domain.SiteVisitStatus;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.listing.api.ListingRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class SiteVisitServiceTest {

  private static final long BROKER = 7L;
  private static final String LEAD_ID = "01JLEAD0000000000000000000";
  private static final String LISTING = "01JLISTING0000000000000000";

  private final MutableClock clock = MutableClock.startingAt("2026-12-05T10:00:00Z");
  private final SiteVisitRepository visits = mock(SiteVisitRepository.class);
  private final LeadRepository leads = mock(LeadRepository.class);
  private final LeadActivityRepository activities = mock(LeadActivityRepository.class);
  private final ListingLookupApi listings = mock(ListingLookupApi.class);
  private final EnquiryRepository enquiries = mock(EnquiryRepository.class);
  private final SiteVisitService service =
      new SiteVisitService(
          visits,
          leads,
          new CrmSupport(leads, activities),
          new CrmAssembler(leads, listings, mock(LocationApi.class)),
          new CrmPropertyRule(listings, enquiries),
          CrmTestProperties.of(
              Duration.ofHours(24),
              new CrmProperties.RateLimits(
                  new RateLimitRule(3, Duration.ofHours(1)),
                  new RateLimitRule(3, Duration.ofHours(1)))),
          clock);
  private Lead lead;

  @BeforeEach
  void setUp() {
    lead =
        Lead.manual(BROKER, 1L, "Ravi", "+919876500001", null, LeadSource.MANUAL, clock.instant());
    ReflectionTestUtils.setField(lead, "id", 55L);
    when(leads.findOwnedForUpdate(LEAD_ID, BROKER)).thenReturn(Optional.of(lead));
    when(visits.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(activities.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(listings.findSummaries(any())).thenReturn(Map.of());
  }

  private Instant later() {
    return clock.instant().plus(Duration.ofDays(1));
  }

  private List<LeadActivity> logged() {
    ArgumentCaptor<LeadActivity> captor = ArgumentCaptor.forClass(LeadActivity.class);
    verify(activities, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
    return captor.getAllValues();
  }

  @ParameterizedTest
  @EnumSource(LeadStage.class)
  void schedulingMovesOnlyNewOrContactedToVisitScheduled(LeadStage from) {
    if (from != LeadStage.NEW) {
      lead.changeStage(from, from == LeadStage.LOST ? "OTHER" : null, null, clock.instant());
    }
    service.schedule(BROKER, LEAD_ID, later(), null, "Bring keys");

    boolean moves = from == LeadStage.NEW || from == LeadStage.CONTACTED;
    assertThat(lead.getStage()).isEqualTo(moves ? LeadStage.SITE_VISIT_SCHEDULED : from);
    List<ActivityType> types = logged().stream().map(LeadActivity::getType).toList();
    assertThat(types)
        .isEqualTo(
            moves
                ? List.of(ActivityType.VISIT, ActivityType.STAGE_CHANGE)
                : List.of(ActivityType.VISIT));
    if (moves) {
      assertThat(logged().get(1).getMetadata())
          .containsEntry("fromStage", from.name())
          .containsEntry("toStage", "SITE_VISIT_SCHEDULED")
          .containsEntry("auto", true);
    }
  }

  private void listing(Long poster, boolean active) {
    when(listings.findRefsByPublicIds(List.of(LISTING)))
        .thenReturn(Map.of(LISTING, new ListingRef(100L, LISTING, poster, active)));
  }

  private void assertNotAllowed() {
    assertThatThrownBy(() -> service.schedule(BROKER, LEAD_ID, later(), LISTING, null))
        .satisfies(t ->
            assertThat(((ApiException) t).getCode()).isEqualTo(CrmErrors.PROPERTY_NOT_ALLOWED));
  }

  @Test
  void visitPropertyFollowsTheCrmPropertyRule() {
    when(listings.findRefsByPublicIds(List.of(LISTING))).thenReturn(Map.of());
    assertNotAllowed(); // unknown: same answer as not allowed
    listing(99L, false);
    assertNotAllowed(); // another poster's DRAFT / REJECTED listing

    listing(BROKER, false); // own listing, any status
    service.schedule(BROKER, LEAD_ID, later(), LISTING, null);
    listing(99L, true); // anyone's ACTIVE listing
    service.schedule(BROKER, LEAD_ID, later(), LISTING, null);
    listing(99L, false);
    when(enquiries.findPropertyIdsByLeadId(55L)).thenReturn(List.of(100L)); // enquired
    service.schedule(BROKER, LEAD_ID, later(), LISTING, null);

    ArgumentCaptor<SiteVisit> saved = ArgumentCaptor.forClass(SiteVisit.class);
    verify(visits, org.mockito.Mockito.times(3)).save(saved.capture());
    assertThat(saved.getAllValues()).allSatisfy(v -> assertThat(v.getPropertyId()).isEqualTo(100L));
  }

  @Test
  void closedVisitsDoNotChangeAndRatingGoesWithCompleted() {
    SiteVisit v = new SiteVisit(55L, BROKER, null, later(), null);
    when(visits.findByPublicIdAndOwnerUserId(v.getPublicId(), BROKER)).thenReturn(Optional.of(v));
    when(leads.findByIdForUpdate(55L)).thenReturn(Optional.of(lead));
    assertThatThrownBy(
            () -> service.update(BROKER, v.getPublicId(), SiteVisitStatus.NO_SHOW, null, null, 3))
        .satisfies(
            t -> assertThat(((ApiException) t).getCode()).isEqualTo(CrmErrors.INVALID_UPDATE));
    service.update(BROKER, v.getPublicId(), SiteVisitStatus.COMPLETED, null, "Liked", 5);
    assertThat(v.getFeedbackRating()).isEqualTo(5);
    assertThatThrownBy(() -> service.update(BROKER, v.getPublicId(), null, later(), null, null))
        .satisfies(
            t -> assertThat(((ApiException) t).getCode()).isEqualTo(CrmErrors.SITE_VISIT_CLOSED));
  }

  @Test
  void visitTimeMustBeInTheFuture() {
    assertThatThrownBy(() -> service.schedule(BROKER, LEAD_ID, clock.instant(), null, null))
        .satisfies(t -> assertThat(((ApiException) t).getCode()).isEqualTo(CrmErrors.TIME_IN_PAST));
    verify(visits, never()).save(any());
  }
}
