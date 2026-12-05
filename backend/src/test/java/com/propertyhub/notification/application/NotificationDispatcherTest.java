package com.propertyhub.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.notification.application.NotificationDeliveryService.Batch;
import com.propertyhub.notification.application.NotificationDeliveryService.SmsClaim;
import com.propertyhub.notification.application.NotificationProperties.Dispatcher;
import com.propertyhub.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationDispatcherTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

  private final NotificationDeliveryService delivery = mock(NotificationDeliveryService.class);
  private final SmsSender sms = mock(SmsSender.class);
  private final MutableClock clock = new MutableClock(NOW);
  private final NotificationProperties props =
      new NotificationProperties(
          Map.of(),
          new Dispatcher(3, 5, Duration.ofMinutes(1), Duration.ofHours(1), Duration.ofMinutes(2)),
          null);

  /** connect 3 s + read 5 s: a send may take up to 8 s. */
  private final Msg91SmsProperties msg91 =
      new Msg91SmsProperties("http://msg91", "key", Duration.ofSeconds(3), Duration.ofSeconds(5));

  private final NotificationDispatcher dispatcher =
      new NotificationDispatcher(delivery, sms, props, msg91, clock);

  private static SmsClaim claim(long id) {
    return new SmsClaim(
        id, 1, "01ID" + id, "+91987654321" + id, "flow-1", Map.of(), NOW.plusSeconds(120));
  }

  @Test
  void sendsEachClaimAndRecordsIt() {
    when(delivery.claimDue(NOW)).thenReturn(new Batch(2, List.of(claim(1), claim(2))));

    assertThat(dispatcher.run()).isEqualTo(2);

    verify(sms).send("+919876543211", "flow-1", Map.of());
    verify(delivery).recordSent(claim(1), NOW);
    verify(delivery).recordSent(claim(2), NOW);
  }

  @Test
  void failuresAreRecordedWithSafeErrors() {
    when(delivery.claimDue(NOW)).thenReturn(new Batch(2, List.of(claim(1), claim(2))));
    doThrow(new SmsDeliveryException("MSG91_REJECTED_PERMANENT", true))
        .when(sms)
        .send(eq("+919876543211"), any(), any());
    doThrow(new IllegalStateException("echo +9198765432102"))
        .when(sms)
        .send(eq("+919876543212"), any(), any());

    dispatcher.run();

    verify(delivery).recordFailure(claim(1), "MSG91_REJECTED_PERMANENT", true, NOW);
    verify(delivery).recordFailure(claim(2), "UNEXPECTED_ERROR IllegalStateException", false, NOW);
  }

  @Test
  void unreachableProviderStopsTheRunAndReleasesTheRest() {
    when(delivery.claimDue(NOW)).thenReturn(new Batch(3, List.of(claim(1), claim(2), claim(3))));
    doThrow(new SmsDeliveryException(SmsDeliveryException.UNREACHABLE, false))
        .when(sms)
        .send(any(), any(), any());

    dispatcher.run();

    verify(sms, times(1)).send(any(), any(), any());
    verify(delivery).recordFailure(claim(1), SmsDeliveryException.UNREACHABLE, false, NOW);
    verify(delivery).release(claim(2), NOW);
    verify(delivery).release(claim(3), NOW);
    verify(delivery, times(1)).claimDue(any()); // no further batch although this one was full
  }

  @Test
  void claimsWhoseLeaseRanOutAreNotSent() {
    clock.advance(Duration.ofMinutes(3));
    when(delivery.claimDue(clock.instant())).thenReturn(new Batch(1, List.of(claim(1))));

    dispatcher.run();

    verify(sms, never()).send(any(), any(), any());
    verify(delivery, never()).recordSent(any(), any());
    verify(delivery, never()).recordFailure(any(), any(), anyBoolean(), any());
  }

  @Test
  void stopsWhenASendCouldOutliveTheLeaseAndReleasesTheUnsentClaims() {
    // Lease ends at NOW + 120 s; the second send would start at NOW + 112 s (+ 8 s budget = lease).
    when(delivery.claimDue(NOW)).thenReturn(new Batch(3, List.of(claim(1), claim(2), claim(3))));
    doAnswer(
            inv -> {
              clock.advance(Duration.ofSeconds(112));
              return null;
            })
        .when(sms)
        .send(eq("+919876543211"), any(), any());

    dispatcher.run();

    verify(sms, times(1)).send(any(), any(), any());
    verify(delivery).recordSent(claim(1), NOW.plusSeconds(112));
    verify(delivery).release(claim(2), NOW.plusSeconds(112));
    verify(delivery).release(claim(3), NOW.plusSeconds(112));
    verify(delivery, never()).recordFailure(any(), any(), anyBoolean(), any());
    verify(delivery, times(1)).claimDue(any());
  }

  @Test
  void sendsWhileTheBudgetStillFitsInTheLease() {
    when(delivery.claimDue(NOW)).thenReturn(new Batch(2, List.of(claim(1), claim(2))));
    doAnswer(
            inv -> {
              clock.advance(Duration.ofSeconds(111));
              return null;
            })
        .when(sms)
        .send(eq("+919876543211"), any(), any());

    dispatcher.run();

    verify(sms, times(2)).send(any(), any(), any());
    verify(delivery, never()).release(any(), any());
  }

  @Test
  void runsBatchesUntilAShortOneAndAtMostTheCap() {
    when(delivery.claimDue(NOW)).thenReturn(new Batch(3, List.of()), new Batch(1, List.of()));
    assertThat(dispatcher.run()).isEqualTo(4);

    NotificationDeliveryService full = mock(NotificationDeliveryService.class);
    when(full.claimDue(NOW)).thenReturn(new Batch(3, List.of()));
    assertThat(new NotificationDispatcher(full, sms, props, msg91, clock).run())
        .isEqualTo(3 * NotificationDispatcher.MAX_BATCHES_PER_RUN);
  }
}
