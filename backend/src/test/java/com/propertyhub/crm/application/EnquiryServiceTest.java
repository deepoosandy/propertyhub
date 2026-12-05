package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.crm.api.EnquiryCreated;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.Enquiry;
import com.propertyhub.crm.domain.EnquiryChannel;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivity;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.crm.domain.LeadStage;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.listing.api.EnquiryTarget;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.shared.security.InMemoryRateLimiter;
import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class EnquiryServiceTest {

  private static final String LISTING = "01JLISTING0000000000000000";
  private static final String BUYER = "01JBUYER000000000000000000";
  private static final String BUYER_PHONE = "+919876541234";
  private static final String POSTER_PHONE = "+919876500000";
  private static final long POSTER_ID = 7L;
  private static final long BUYER_ID = 9L;
  private static final long PROPERTY_ID = 100L;
  private static final String IP = "203.0.113.9";

  private final MutableClock clock = MutableClock.startingAt("2026-12-05T10:00:00Z");
  private final EnquiryRepository enquiries = mock(EnquiryRepository.class);
  private final LeadRepository leads = mock(LeadRepository.class);
  private final LeadActivityRepository activities = mock(LeadActivityRepository.class);
  private final ListingLookupApi listings = mock(ListingLookupApi.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final NotificationApi notifications = mock(NotificationApi.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
  private final CrmProperties properties =
      CrmTestProperties.of(
          Duration.ofHours(24),
          new CrmProperties.RateLimits(
              new RateLimitRule(3, Duration.ofHours(1)),
              new RateLimitRule(10, Duration.ofHours(1))));

  private EnquiryService service;

  @BeforeEach
  void setUp() {
    service =
        new EnquiryService(
            enquiries,
            leads,
            activities,
            listings,
            identity,
            notifications,
            new InMemoryRateLimiter(clock),
            properties,
            events,
            txManager,
            clock);
    when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    when(listings.findActiveForEnquiry(LISTING))
        .thenReturn(Optional.of(new EnquiryTarget(PROPERTY_ID, LISTING, POSTER_ID, "Flat", 1L)));
    when(listings.findSummaries(any())).thenReturn(Map.of());
    when(identity.findContact(POSTER_ID))
        .thenReturn(
            Optional.of(new UserContact(POSTER_ID, "P", "Poster", POSTER_PHONE, true, null, true)));
    when(identity.findActiveContact(BUYER))
        .thenReturn(
            Optional.of(
                new UserContact(
                    BUYER_ID, BUYER, "Profile Name", BUYER_PHONE, true, "b@x.in", true)));
    when(identity.normalizePhone(anyString()))
        .thenAnswer(inv -> Optional.of(BUYER_PHONE).filter(p -> p.endsWith(inv.getArgument(0))));
    when(leads.saveAndFlush(any())).thenAnswer(inv -> withId(inv.getArgument(0), 55L));
    when(enquiries.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), 77L));
  }

  private static <T> T withId(T entity, long id) {
    ReflectionTestUtils.setField(entity, "id", id);
    return entity;
  }

  private static EnquiryCommand command(String name, String message) {
    return new EnquiryCommand(name, null, null, null, message, null);
  }

  private static EnquiryCommand anonymous(String phone) {
    return new EnquiryCommand("Anon", phone, "01JABCDEFGHJKMNPQRSTVWXYZ1", "123456", "Hi", null);
  }

  private static String codeOf(Throwable t) {
    return ((ApiException) t).getCode();
  }

  @Test
  void signedInEnquiryCreatesLeadEnquiryActivityAndEvent() {
    EnquiryView view = service.create(BUYER, LISTING, command(" ", " Is it available? "), IP);

    ArgumentCaptor<Lead> lead = ArgumentCaptor.forClass(Lead.class);
    verify(leads).saveAndFlush(lead.capture());
    assertThat(lead.getValue().getOwnerUserId()).isEqualTo(POSTER_ID);
    assertThat(lead.getValue().getContactPhone()).isEqualTo(BUYER_PHONE);
    assertThat(lead.getValue().getContactName()).isEqualTo("Profile Name");
    assertThat(lead.getValue().getSource()).isEqualTo(LeadSource.ENQUIRY);
    assertThat(lead.getValue().getStage()).isEqualTo(LeadStage.NEW);
    assertThat(lead.getValue().getCityId()).isEqualTo(1L);
    assertThat(lead.getValue().getInterestedPropertyIds()).containsExactly(PROPERTY_ID);

    ArgumentCaptor<Enquiry> enquiry = ArgumentCaptor.forClass(Enquiry.class);
    verify(enquiries).save(enquiry.capture());
    Enquiry e = enquiry.getValue();
    assertThat(e.getLeadId()).isEqualTo(55L);
    assertThat(e.getBuyerUserId()).isEqualTo(BUYER_ID);
    assertThat(e.getBuyerEmail()).isEqualTo("b@x.in");
    assertThat(e.getMessage()).isEqualTo("Is it available?");
    assertThat(e.getChannel()).isEqualTo(EnquiryChannel.FORM);
    assertThat(e.getCityId()).isEqualTo(1L);
    assertThat(e.getCreatedAt()).isEqualTo(clock.instant());

    ArgumentCaptor<LeadActivity> activity = ArgumentCaptor.forClass(LeadActivity.class);
    verify(activities).save(activity.capture());
    assertThat(activity.getValue().getBody()).isEqualTo("Is it available?");
    assertThat(activity.getValue().getMetadata())
        .containsEntry("kind", "ENQUIRY")
        .containsEntry("enquiryId", e.getPublicId());

    ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    verify(events).publishEvent(event.capture());
    assertThat(event.getValue())
        .isInstanceOfSatisfying(
            EnquiryCreated.class,
            ev -> {
              assertThat(ev.newLead()).isTrue();
              assertThat(ev.leadId()).isEqualTo(55L);
              assertThat(ev.posterUserId()).isEqualTo(POSTER_ID);
            });
    assertThat(view.buyerPhone()).isNull();
    assertThat(view.buyerName()).isEqualTo("Profile Name");
  }

  @Test
  void secondEnquiryJoinsTheLiveLead() {
    Lead existing =
        withId(Lead.fromEnquiry(POSTER_ID, 2L, null, BUYER_PHONE, null, clock.instant()), 55L);
    existing.recordEnquiry(null, null, 99L, clock.instant());
    when(leads.findLiveForUpdate(POSTER_ID, BUYER_PHONE)).thenReturn(Optional.of(existing));

    service.create(BUYER, LISTING, command("Ravi", null), IP);

    verify(leads, never()).saveAndFlush(any());
    assertThat(existing.getInterestedPropertyIds()).containsExactly(99L, PROPERTY_ID);
    assertThat(existing.getContactName()).isEqualTo("Ravi");
    assertThat(existing.getContactEmail()).isEqualTo("b@x.in");
    // the listing is in city 1; the lead keeps the city of its first enquiry
    assertThat(existing.getCityId()).isEqualTo(2L);
  }

  @Test
  void sameListingWithinTheWindowIsTooSoon() {
    Instant last = clock.instant().minus(Duration.ofHours(23));
    when(enquiries.findLatestSince(
            eq(PROPERTY_ID), eq(BUYER_PHONE), eq(clock.instant().minus(Duration.ofHours(24)))))
        .thenReturn(last);

    assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
        .isInstanceOfSatisfying(
            TooManyRequestsException.class,
            t -> {
              assertThat(t.getCode()).isEqualTo(CrmErrors.ENQUIRY_TOO_SOON);
              assertThat(t.getRetryAfterSeconds()).isEqualTo(3600);
            });
    verify(enquiries, never()).save(any());
    verify(events, never()).publishEvent(any());
  }

  @Test
  void notActiveListingIsNotFound() {
    when(listings.findActiveForEnquiry(LISTING)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.LISTING_NOT_FOUND));
  }

  @Test
  void posterCannotEnquireAboutOwnListing() {
    when(listings.findActiveForEnquiry(LISTING))
        .thenReturn(Optional.of(new EnquiryTarget(PROPERTY_ID, LISTING, BUYER_ID, "Flat", 1L)));
    when(identity.findContact(BUYER_ID))
        .thenReturn(
            Optional.of(new UserContact(BUYER_ID, BUYER, "Me", BUYER_PHONE, true, null, true)));
    assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
        .isInstanceOf(BadRequestException.class)
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.OWN_LISTING_ENQUIRY));
  }

  @Test
  void anonymousPosterPhoneIsRejectedOnlyAfterTheOtp() {
    when(identity.normalizePhone("9876500000")).thenReturn(Optional.of(POSTER_PHONE));
    when(identity.verifyEnquiryOtp(any(), any(), eq(POSTER_PHONE), any()))
        .thenThrow(new BadRequestException("OTP_INVALID", "x"));
    // without a valid OTP the caller learns nothing about who posted the listing
    assertThatThrownBy(() -> service.create(null, LISTING, anonymous("9876500000"), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo("OTP_INVALID"));

    org.mockito.Mockito.reset(identity);
    when(identity.normalizePhone("9876500000")).thenReturn(Optional.of(POSTER_PHONE));
    when(identity.findContact(POSTER_ID))
        .thenReturn(
            Optional.of(new UserContact(POSTER_ID, "P", "Poster", POSTER_PHONE, true, null, true)));
    when(identity.verifyEnquiryOtp(any(), any(), eq(POSTER_PHONE), any())).thenReturn(POSTER_PHONE);
    when(identity.findActiveUserIdByPhone(POSTER_PHONE)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.create(null, LISTING, anonymous("9876500000"), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.OWN_LISTING_ENQUIRY));
    verify(enquiries, never()).save(any());
  }

  @Test
  void anonymousRecentEnquiryIsNotRevealedBeforeTheOtp() {
    // the phone did enquire an hour ago, but an unproven caller must not learn that
    when(enquiries.findLatestSince(eq(PROPERTY_ID), eq(BUYER_PHONE), any()))
        .thenReturn(clock.instant().minus(Duration.ofHours(1)));
    when(identity.verifyEnquiryOtp(any(), any(), eq(BUYER_PHONE), any()))
        .thenThrow(new BadRequestException("OTP_INVALID", "x"));
    assertThatThrownBy(() -> service.create(null, LISTING, anonymous("9876541234"), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo("OTP_INVALID"));
    verify(enquiries, never()).findLatestSince(any(), any(), any());
  }

  @Test
  void signedInBuyerNeedsAVerifiedPhone() {
    when(identity.findActiveContact(BUYER))
        .thenReturn(
            Optional.of(new UserContact(BUYER_ID, BUYER, "N", BUYER_PHONE, false, null, true)));
    assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.PHONE_NOT_VERIFIED));
    verify(enquiries, never()).save(any());
  }

  @Test
  void anonymousEnquiryUsesTheOtpVerifiedPhone() {
    when(identity.verifyEnquiryOtp("01JABCDEFGHJKMNPQRSTVWXYZ1", "123456", BUYER_PHONE, IP))
        .thenReturn(BUYER_PHONE);
    when(identity.findActiveUserIdByPhone(BUYER_PHONE)).thenReturn(Optional.of(BUYER_ID));

    service.create(null, LISTING, anonymous("9876541234"), IP);

    ArgumentCaptor<Enquiry> enquiry = ArgumentCaptor.forClass(Enquiry.class);
    verify(enquiries).save(enquiry.capture());
    assertThat(enquiry.getValue().getBuyerPhone()).isEqualTo(BUYER_PHONE);
    assertThat(enquiry.getValue().getBuyerName()).isEqualTo("Anon");
    assertThat(enquiry.getValue().getBuyerUserId()).isEqualTo(BUYER_ID);
  }

  private List<NotificationRequest> enqueued() {
    ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
    verify(notifications, org.mockito.Mockito.atLeast(0)).enqueue(captor.capture());
    return captor.getAllValues();
  }

  @Test
  void enquiryAlertsPosterAndSignedInBuyerAndCountsTheEnquiry() {
    service.create(BUYER, LISTING, command("Ravi", null), IP);

    ArgumentCaptor<Enquiry> enquiry = ArgumentCaptor.forClass(Enquiry.class);
    verify(enquiries).save(enquiry.capture());
    ArgumentCaptor<Lead> lead = ArgumentCaptor.forClass(Lead.class);
    verify(leads).saveAndFlush(lead.capture());
    verify(listings).recordEnquiry(PROPERTY_ID);

    Map<String, String> payload = Map.of("buyerName", "Ravi", "propertyTitle", "Flat");
    assertThat(enqueued())
        .containsExactly(
            new NotificationRequest(
                POSTER_ID,
                NotificationChannel.SMS,
                "ENQUIRY_RECEIVED",
                POSTER_PHONE,
                payload,
                null,
                null),
            NotificationRequest.inApp(
                POSTER_ID,
                "ENQUIRY_RECEIVED",
                payload,
                null,
                NotificationTarget.lead(lead.getValue().getPublicId())),
            new NotificationRequest(
                BUYER_ID,
                NotificationChannel.SMS,
                "ENQUIRY_CONFIRMATION",
                BUYER_PHONE,
                payload,
                null,
                null),
            NotificationRequest.inApp(
                BUYER_ID,
                "ENQUIRY_CONFIRMATION",
                payload,
                null,
                NotificationTarget.enquiry(enquiry.getValue().getPublicId())));
  }

  @Test
  void guestBuyerGetsOnlyAnSmsAndNoPhoneInAnyPayload() {
    when(identity.verifyEnquiryOtp(any(), any(), eq(BUYER_PHONE), any())).thenReturn(BUYER_PHONE);
    when(identity.findActiveUserIdByPhone(BUYER_PHONE)).thenReturn(Optional.empty());

    service.create(
        null,
        LISTING,
        new EnquiryCommand(null, "9876541234", "01JABCDEFGHJKMNPQRSTVWXYZ1", "123456", null, null),
        IP);

    List<NotificationRequest> sent = enqueued();
    assertThat(sent)
        .extracting(NotificationRequest::channel, NotificationRequest::templateCode)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(NotificationChannel.SMS, "ENQUIRY_RECEIVED"),
            org.assertj.core.groups.Tuple.tuple(NotificationChannel.IN_APP, "ENQUIRY_RECEIVED"),
            org.assertj.core.groups.Tuple.tuple(NotificationChannel.SMS, "ENQUIRY_CONFIRMATION"));
    assertThat(sent.get(2).recipient()).isEqualTo(BUYER_PHONE);
    assertThat(sent.get(2).userId()).isNull();
    assertThat(sent)
        .allSatisfy(r -> {
          assertThat(r.payload())
              .containsEntry("buyerName", EnquiryService.UNNAMED_BUYER)
              .containsOnlyKeys("buyerName", "propertyTitle");
          assertThat(r.payload().values()).noneMatch(v -> v.contains("9876541234"));
        });
  }

  @Test
  void rejectedEnquiryNotifiesNobody() {
    when(enquiries.findLatestSince(eq(PROPERTY_ID), eq(BUYER_PHONE), any()))
        .thenReturn(clock.instant().minus(Duration.ofHours(1)));

    assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
        .isInstanceOf(TooManyRequestsException.class);
    verify(notifications, never()).enqueue(any());
    verify(listings, never()).recordEnquiry(org.mockito.ArgumentMatchers.anyLong());
  }

  @Test
  void anonymousWithoutOtpOrWithBadPhoneIsRejected() {
    assertThatThrownBy(() ->
            service.create(
                null, LISTING, new EnquiryCommand(null, BUYER_PHONE, null, null, null, null), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.OTP_REQUIRED));
    assertThatThrownBy(() -> service.create(null, LISTING, anonymous("12345"), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.INVALID_PHONE));
    verify(identity, never()).verifyEnquiryOtp(any(), any(), any(), any());
  }

  @Test
  void lostLeadInsertRaceIsRetriedAndJoinsTheWinner() {
    Lead winner =
        withId(Lead.fromEnquiry(POSTER_ID, 1L, "W", BUYER_PHONE, null, clock.instant()), 66L);
    when(leads.findLiveForUpdate(POSTER_ID, BUYER_PHONE))
        .thenReturn(Optional.empty())
        .thenReturn(Optional.of(winner));
    doThrow(new DataIntegrityViolationException("dup")).when(leads).saveAndFlush(any());

    service.create(BUYER, LISTING, command(null, null), IP);

    verify(leads, times(1)).saveAndFlush(any());
    verify(txManager).rollback(any());
    ArgumentCaptor<Enquiry> enquiry = ArgumentCaptor.forClass(Enquiry.class);
    verify(enquiries).save(enquiry.capture());
    assertThat(enquiry.getValue().getLeadId()).isEqualTo(66L);
  }

  @Test
  void enquiriesAreRateLimitedPerIp() {
    when(listings.findActiveForEnquiry(LISTING)).thenReturn(Optional.empty());
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
          .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.LISTING_NOT_FOUND));
    }
    assertThatThrownBy(() -> service.create(BUYER, LISTING, command(null, null), IP))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(CrmErrors.RATE_LIMITED));
  }

  @Test
  void receivedListShowsTheBuyerPhoneSentListDoesNot() {
    when(identity.findActiveUserId(BUYER)).thenReturn(Optional.of(BUYER_ID));
    Enquiry e =
        Enquiry.create(
            new Enquiry.Details(
                PROPERTY_ID,
                1L,
                BUYER_ID,
                BUYER_ID,
                "N",
                BUYER_PHONE,
                null,
                "m",
                EnquiryChannel.FORM,
                com.propertyhub.crm.domain.EnquirySource.WEB),
            55L,
            clock.instant());
    org.springframework.data.domain.Page<Enquiry> page =
        new org.springframework.data.domain.PageImpl<>(List.of(e));
    when(enquiries.findByPosterUserId(eq(BUYER_ID), any())).thenReturn(page);
    when(enquiries.findByBuyerUserId(eq(BUYER_ID), any())).thenReturn(page);

    assertThat(service.received(BUYER, 0, 20).items().get(0).buyerPhone()).isEqualTo(BUYER_PHONE);
    assertThat(service.sent(BUYER, 0, 20).items().get(0).buyerPhone()).isNull();
    verify(listings, times(2)).findSummaries(List.of(PROPERTY_ID));
  }
}
