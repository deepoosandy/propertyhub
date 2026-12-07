package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.crm.domain.FollowUpRepository;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.subscription.api.EntitlementApi;
import com.propertyhub.support.MutableClock;
import com.propertyhub.support.TestPlans;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class DailySummaryServiceTest {

  // 08:00 IST = 02:30 UTC
  private final MutableClock clock = MutableClock.startingAt("2026-12-05T02:30:00Z");
  private final FollowUpRepository followUps = mock(FollowUpRepository.class);
  private final SiteVisitRepository visits = mock(SiteVisitRepository.class);
  private final NotificationApi notifications = mock(NotificationApi.class);
  private final EntitlementApi entitlements = mock(EntitlementApi.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
  private final DailySummaryService service;

  DailySummaryServiceTest() {
    when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    CrmProperties props =
        CrmTestProperties.of(
            Duration.ofHours(24),
            new CrmProperties.RateLimits(
                new RateLimitRule(3, Duration.ofHours(1)),
                new RateLimitRule(3, Duration.ofHours(1))));
    service =
        new DailySummaryService(
            followUps, visits, notifications, entitlements, identity, props, txManager, clock);
    when(entitlements.effectivePlan(anyLong())).thenReturn(TestPlans.starter());
  }

  @Test
  void oneSummaryPerEntitledBrokerAndLocalDay() {
    Instant from = Instant.parse("2026-12-04T18:30:00Z"); // 5 Dec 00:00 IST
    Instant to = Instant.parse("2026-12-05T18:30:00Z");
    when(followUps.countOpenByOwner(from, to))
        .thenReturn(List.<Object[]>of(new Object[] {1L, 2L}, new Object[] {2L, 1L}));
    when(visits.countScheduledByOwner(from, to))
        .thenReturn(List.<Object[]>of(new Object[] {1L, 1L}, new Object[] {3L, 4L}));
    when(entitlements.hasCrmAccess(1L)).thenReturn(true);
    when(entitlements.hasCrmAccess(2L)).thenReturn(false); // lost verification since
    when(entitlements.hasCrmAccess(3L)).thenReturn(true);
    LocalDate day = LocalDate.parse("2026-12-05");
    when(followUps.claimDailySummary(eq(1L), eq(day), any())).thenReturn(1);
    when(followUps.claimDailySummary(eq(3L), eq(day), any())).thenReturn(0); // already sent

    assertThat(service.run()).isEqualTo(1);

    ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
    verify(notifications, times(1)).enqueue(sent.capture());
    assertThat(sent.getValue().userId()).isEqualTo(1L);
    assertThat(sent.getValue().templateCode()).isEqualTo("DAILY_SUMMARY");
    assertThat(sent.getValue().payload()).isEqualTo(Map.of("followUps", "2", "siteVisits", "1"));
    verify(followUps, never()).claimDailySummary(eq(2L), any(), any());
  }

  @Test
  void planWithDailySummarySmsAlsoSendsAnSms() {
    Instant from = Instant.parse("2026-12-04T18:30:00Z");
    Instant to = Instant.parse("2026-12-05T18:30:00Z");
    when(followUps.countOpenByOwner(from, to)).thenReturn(List.<Object[]>of(new Object[] {1L, 2L}));
    when(visits.countScheduledByOwner(from, to)).thenReturn(List.of());
    when(entitlements.hasCrmAccess(1L)).thenReturn(true);
    when(entitlements.effectivePlan(1L)).thenReturn(TestPlans.pro());
    when(identity.findContact(1L))
        .thenReturn(
            Optional.of(new UserContact(1L, "01B", "Amit", "+919800000001", true, null, true)));
    when(followUps.claimDailySummary(eq(1L), any(), any())).thenReturn(1);

    assertThat(service.run()).isEqualTo(1);

    ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
    verify(notifications, times(2)).enqueue(sent.capture());
    NotificationRequest sms = sent.getAllValues().get(1);
    assertThat(sms.channel()).isEqualTo(NotificationChannel.SMS);
    assertThat(sms.recipient()).isEqualTo("+919800000001");
    assertThat(sms.templateCode()).isEqualTo("DAILY_SUMMARY");
    assertThat(sms.payload()).isEqualTo(Map.of("followUps", "2", "siteVisits", "0"));
  }
}
