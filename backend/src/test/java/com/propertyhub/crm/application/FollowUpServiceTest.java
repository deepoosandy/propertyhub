package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.crm.application.FollowUpService.Action;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.FollowUp;
import com.propertyhub.crm.domain.FollowUpRepository;
import com.propertyhub.crm.domain.FollowUpStatus;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.crm.domain.LeadSource;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.support.MutableClock;
import com.propertyhub.support.TestPlans;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class FollowUpServiceTest {

  private static final long BROKER = 7L;
  private static final String LEAD_ID = "01JLEAD0000000000000000000";

  private final MutableClock clock = MutableClock.startingAt("2026-12-05T10:00:00Z");
  private final FollowUpRepository followUps = mock(FollowUpRepository.class);
  private final LeadRepository leads = mock(LeadRepository.class);
  private final LeadActivityRepository activities = mock(LeadActivityRepository.class);
  private final NotificationApi notifications = mock(NotificationApi.class);
  private final EntitlementApi entitlements = mock(EntitlementApi.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final FollowUpService service =
      new FollowUpService(
          followUps,
          leads,
          new CrmSupport(leads, activities),
          notifications,
          entitlements,
          identity,
          clock);
  private Lead lead;

  @BeforeEach
  void setUp() {
    when(entitlements.effectivePlan(BROKER)).thenReturn(TestPlans.starter());
    lead =
        Lead.manual(BROKER, 1L, "Ravi", "+919876500001", null, LeadSource.MANUAL, clock.instant());
    ReflectionTestUtils.setField(lead, "id", 55L);
    when(leads.findOwnedForUpdate(LEAD_ID, BROKER)).thenReturn(Optional.of(lead));
    when(leads.findByIdForUpdate(55L)).thenReturn(Optional.of(lead));
    when(followUps.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(activities.save(any())).thenAnswer(inv -> inv.getArgument(0));
  }

  private static String code(Throwable t) {
    return ((ApiException) t).getCode();
  }

  @Test
  void createSchedulesAnInAppReminderAtTheDueTimeAndSyncsTheLead() {
    Instant due = clock.instant().plus(Duration.ofHours(3));
    var view = service.create(BROKER, LEAD_ID, due, " Call ");

    ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
    verify(notifications).enqueue(sent.capture());
    NotificationRequest r = sent.getValue();
    assertThat(r.channel()).isEqualTo(NotificationChannel.IN_APP);
    assertThat(r.templateCode()).isEqualTo("FOLLOW_UP_DUE");
    assertThat(r.userId()).isEqualTo(BROKER);
    assertThat(r.scheduledAt()).isEqualTo(due);
    assertThat(r.payload()).containsEntry("leadName", "Ravi").containsEntry("note", "Call");
    assertThat(r.target())
        .isEqualTo(new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, view.id()));
    verify(leads).syncNextFollowUp(55L);
  }

  @Test
  void planWithSmsRemindersAlsoSchedulesAnSmsToTheBroker() {
    when(entitlements.effectivePlan(BROKER)).thenReturn(TestPlans.pro());
    when(identity.findContact(BROKER))
        .thenReturn(
            Optional.of(new UserContact(BROKER, "01B", "Amit", "+919800000007", true, null, true)));
    Instant due = clock.instant().plus(Duration.ofHours(3));
    var view = service.create(BROKER, LEAD_ID, due, "Call");

    ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
    verify(notifications, times(2)).enqueue(sent.capture());
    NotificationRequest sms = sent.getAllValues().get(1);
    assertThat(sms.channel()).isEqualTo(NotificationChannel.SMS);
    assertThat(sms.recipient()).isEqualTo("+919800000007");
    assertThat(sms.templateCode()).isEqualTo("FOLLOW_UP_DUE");
    assertThat(sms.scheduledAt()).isEqualTo(due);
    assertThat(sms.target())
        .isEqualTo(new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, view.id()));
  }

  @Test
  void dueTimeMustBeInTheFuture() {
    assertThatThrownBy(() -> service.create(BROKER, LEAD_ID, clock.instant(), null))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.TIME_IN_PAST));
    verify(followUps, never()).save(any());
  }

  private FollowUp open() {
    FollowUp f = new FollowUp(55L, BROKER, clock.instant().plus(Duration.ofDays(1)), "old");
    when(followUps.findByPublicIdAndOwnerUserId(f.getPublicId(), BROKER))
        .thenReturn(Optional.of(f));
    return f;
  }

  @Test
  void rescheduleMovesTheReminder() {
    FollowUp f = open();
    Instant due = clock.instant().plus(Duration.ofDays(2));
    service.update(BROKER, f.getPublicId(), null, due, null);

    InOrder order = inOrder(notifications);
    order
        .verify(notifications)
        .cancelUpcoming(new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, f.getPublicId()));
    ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
    order.verify(notifications).enqueue(sent.capture());
    assertThat(sent.getValue().scheduledAt()).isEqualTo(due);
    assertThat(f.getDueAt()).isEqualTo(due);
  }

  @Test
  void doneAndCancelWithdrawTheReminder() {
    FollowUp done = open();
    service.update(BROKER, done.getPublicId(), FollowUpStatus.DONE, null, "Went well");
    assertThat(done.getStatus()).isEqualTo(FollowUpStatus.DONE);
    assertThat(done.getOutcomeNote()).isEqualTo("Went well");
    FollowUp cancelled = open();
    service.update(BROKER, cancelled.getPublicId(), FollowUpStatus.CANCELLED, null, null);
    assertThat(cancelled.getStatus()).isEqualTo(FollowUpStatus.CANCELLED);
    verify(notifications)
        .cancelUpcoming(
            new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, done.getPublicId()));
    verify(notifications)
        .cancelUpcoming(
            new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, cancelled.getPublicId()));
    verify(notifications, never()).enqueue(any());
  }

  @Test
  void closedFollowUpsDoNotChange() {
    FollowUp f = open();
    f.complete(null, clock.instant());
    assertThatThrownBy(
            () -> service.update(BROKER, f.getPublicId(), FollowUpStatus.CANCELLED, null, null))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.FOLLOW_UP_CLOSED));
  }

  @Test
  void exactlyOneActionPerUpdate() {
    Instant at = clock.instant();
    assertThat(FollowUpService.action(FollowUpStatus.DONE, null, null)).isEqualTo(Action.COMPLETE);
    assertThat(FollowUpService.action(null, at, null)).isEqualTo(Action.RESCHEDULE);
    assertThat(FollowUpService.action(null, null, "n")).isEqualTo(Action.EDIT_NOTE);
    assertThatThrownBy(() -> FollowUpService.action(FollowUpStatus.DONE, at, null))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.INVALID_UPDATE));
    assertThatThrownBy(() -> FollowUpService.action(FollowUpStatus.MISSED, null, null))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.INVALID_UPDATE));
    assertThatThrownBy(() -> FollowUpService.action(null, null, null))
        .satisfies(t -> assertThat(code(t)).isEqualTo(CrmErrors.INVALID_UPDATE));
  }
}
