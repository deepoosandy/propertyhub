package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.crm.application.LeadCommands.Changes;
import com.propertyhub.crm.application.LeadCommands.NewLead;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.FollowUpRepository;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivity;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadSearch;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.support.MutableClock;
import com.propertyhub.support.TestPlans;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class LeadServiceTest {

  private static final long BROKER = 7L;
  private static final String LEAD_ID = "01JLEAD0000000000000000000";
  private static final String PHONE = "+919876500001";

  private final MutableClock clock = MutableClock.startingAt("2026-12-05T10:00:00Z");
  private final LeadRepository leads = mock(LeadRepository.class);
  private final LeadActivityRepository activities = mock(LeadActivityRepository.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final EntitlementApi entitlements = mock(EntitlementApi.class);
  private final LocationApi locations = mock(LocationApi.class);
  private final ListingLookupApi listings = mock(ListingLookupApi.class);
  private final LeadService service =
      new LeadService(
          leads,
          mock(LeadSearch.class),
          activities,
          mock(EnquiryRepository.class),
          mock(FollowUpRepository.class),
          mock(SiteVisitRepository.class),
          new CrmSupport(leads, activities),
          new CrmAssembler(leads, listings, locations),
          identity,
          locations,
          new CrmPropertyRule(listings, mock(EnquiryRepository.class)),
          mock(NotificationApi.class),
          entitlements,
          CrmTestProperties.of(
              Duration.ofHours(24),
              new CrmProperties.RateLimits(
                  new RateLimitRule(3, Duration.ofHours(1)),
                  new RateLimitRule(3, Duration.ofHours(1)))),
          clock);
  private Lead lead;

  @BeforeEach
  void setUp() {
    lead = Lead.manual(BROKER, 1L, "Ravi", PHONE, null, LeadSource.MANUAL, clock.instant());
    ReflectionTestUtils.setField(lead, "id", 55L);
    when(leads.findOwnedForUpdate(LEAD_ID, BROKER)).thenReturn(Optional.of(lead));
    when(identity.normalizePhone(any()))
        .thenAnswer(
            inv -> Optional.of("+91" + ((String) inv.getArgument(0)).replaceAll("^\\+91", "")));
    CityRef lucknow = new CityRef(1L, "01JCITY", "lucknow", "Lucknow", true, "UP", null, null);
    when(locations.findActiveCityBySlug("lucknow")).thenReturn(Optional.of(lucknow));
    when(locations.findActiveCityBySlug("balrampur"))
        .thenReturn(
            Optional.of(
                new CityRef(2L, "01JCITY2", "balrampur", "Balrampur", true, "UP", null, null)));
    when(locations.findCitiesByIds(any())).thenReturn(List.of(lucknow));
    when(identity.findBrokerOperatingCityIds(BROKER)).thenReturn(List.of(1L));
    when(listings.findSummaries(any())).thenReturn(Map.of());
    when(activities.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(entitlements.effectivePlan(BROKER)).thenReturn(TestPlans.pro());
  }

  private static String code(Throwable t) {
    return ((ApiException) t).getCode();
  }

  private static Changes stage(LeadStage stage, String reason, String note) {
    return new Changes(0, stage, reason, note, null, null, null, null, null, null, null);
  }

  @Test
  void lostNeedsAConfiguredReasonAndIsLogged() {
    assertThatThrownBy(() -> service.update(BROKER, LEAD_ID, stage(LeadStage.LOST, null, null)))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.LOST_REASON_REQUIRED));
    assertThatThrownBy(
            () -> service.update(BROKER, LEAD_ID, stage(LeadStage.LOST, "TOO_FAR", null)))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.INVALID_LOST_REASON));
    assertThatThrownBy(() -> service.update(BROKER, LEAD_ID, stage(LeadStage.WON, "OTHER", null)))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.INVALID_UPDATE));

    var view = service.update(BROKER, LEAD_ID, stage(LeadStage.LOST, "NOT_REACHABLE", " x "));
    assertThat(view.stage()).isEqualTo("LOST");
    assertThat(view.lostReason()).isEqualTo("NOT_REACHABLE");
    ArgumentCaptor<LeadActivity> logged = ArgumentCaptor.forClass(LeadActivity.class);
    verify(activities).save(logged.capture());
    assertThat(logged.getValue().getBody()).isEqualTo("x");
    assertThat(logged.getValue().getMetadata())
        .containsEntry("fromStage", "NEW")
        .containsEntry("toStage", "LOST")
        .containsEntry("lostReason", "NOT_REACHABLE");
  }

  @Test
  void staleVersionIsAConflict() {
    Changes stale =
        new Changes(3, LeadStage.WON, null, null, null, null, null, null, null, null, null);
    assertThatThrownBy(() -> service.update(BROKER, LEAD_ID, stale))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.VERSION_CONFLICT));
  }

  @Test
  void duplicatePhoneNamesTheExistingLead() {
    Lead other =
        Lead.manual(BROKER, 1L, "Old", "+919876500002", null, LeadSource.MANUAL, clock.instant());
    ReflectionTestUtils.setField(other, "id", 56L);
    when(leads.findLive(BROKER, "+919876500002")).thenReturn(Optional.of(other));
    NewLead in =
        new NewLead("New", "9876500002", null, LeadSource.REFERRAL, "lucknow", null, null, null);
    assertThatThrownBy(() -> service.create(BROKER, in))
        .satisfies(t -> {
          assertThat(code(t)).isEqualTo(CrmErrors.LEAD_DUPLICATE);
          assertThat(((ApiException) t).getProperties())
              .containsEntry("leadId", other.getPublicId());
        });
    Changes phone =
        new Changes(0, null, null, null, null, "9876500002", null, null, null, null, null);
    assertThatThrownBy(() -> service.update(BROKER, LEAD_ID, phone))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.LEAD_DUPLICATE));
    verify(leads, never()).saveAndFlush(any());
  }

  @Test
  void manualLeadCityMustBeServed() {
    NewLead in =
        new NewLead("New", "9876500003", null, LeadSource.MANUAL, "balrampur", null, null, null);
    assertThatThrownBy(() -> service.create(BROKER, in))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.CITY_NOT_SERVED));
    var created =
        service.create(
            BROKER,
            new NewLead("New", "9876500003", null, LeadSource.MANUAL, "lucknow", null, null, null));
    assertThat(created.city().slug()).isEqualTo("lucknow");
    assertThat(created.source()).isEqualTo("MANUAL");
  }

  @Test
  void manualLeadIsRefusedAtThePlansOpenLeadLimit() {
    when(entitlements.effectivePlan(BROKER)).thenReturn(TestPlans.starter());
    when(leads.countOpen(BROKER)).thenReturn(50L);
    NewLead in =
        new NewLead("New", "9876500004", null, LeadSource.MANUAL, "lucknow", null, null, null);
    assertThatThrownBy(() -> service.create(BROKER, in))
        .satisfies(t -> {
          assertThat(code(t)).isEqualTo(CrmErrors.LEAD_LIMIT_REACHED);
          assertThat(((ApiException) t).getProperties()).containsEntry("limit", 50);
        });
    when(leads.countOpen(BROKER)).thenReturn(49L);
    assertThat(service.create(BROKER, in).source()).isEqualTo("MANUAL");
  }

  @Test
  void unlimitedPlanSkipsTheOpenLeadCount() {
    service.create(
        BROKER,
        new NewLead("New", "9876500005", null, LeadSource.MANUAL, "lucknow", null, null, null));
    verify(leads, never()).countOpen(anyLong());
  }

  @org.junit.jupiter.api.Test
  void likeWildcardsAreEscapedForEscapeBang() {
    assertThat(LeadService.escapeLike("a_b%c!d\\e")).isEqualTo("a!_b!%c!!d\\e");
  }
}
