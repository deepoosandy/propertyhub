package com.propertyhub.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.application.NotificationDeliveryService.Batch;
import com.propertyhub.notification.application.NotificationDeliveryService.SmsClaim;
import com.propertyhub.notification.application.NotificationProperties.Dispatcher;
import com.propertyhub.notification.application.NotificationProperties.Template;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.notification.domain.NotificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class NotificationDeliveryServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
  private static final Duration LEASE = Duration.ofMinutes(2);
  private static final String PHONE = "+919876543210";

  private final NotificationRepository repo = mock(NotificationRepository.class);
  private final NotificationProperties props =
      new NotificationProperties(
          Map.of("ENQUIRY_RECEIVED", new Template("t", "b", "flow-1")),
          new Dispatcher(10, 3, Duration.ofMinutes(1), Duration.ofMinutes(3), LEASE),
          null);
  private final NotificationDeliveryService service =
      new NotificationDeliveryService(repo, new NotificationTemplateCatalog(props), props);

  private static Notification smsRow(String template) {
    return new Notification(
        7L, NotificationChannel.SMS, template, PHONE, Map.of("propertyTitle", "Flat"), NOW, null);
  }

  /** Claims one row and makes the repository return it for the recording step. */
  private SmsClaim claim(Notification n, Instant at) {
    when(repo.lockDue(at, 10)).thenReturn(List.of(n));
    Batch batch = service.claimDue(at);
    assertThat(batch.sms()).hasSize(1);
    SmsClaim claim = batch.sms().get(0);
    when(repo.findById(claim.id())).thenReturn(Optional.of(n));
    return claim;
  }

  @Test
  void claimCountsTheAttemptAndLeasesTheRow() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    SmsClaim claim = claim(n, NOW);

    assertThat(n.getAttempts()).isEqualTo(1);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(LEASE));
    assertThat(claim.leaseUntil()).isEqualTo(NOW.plus(LEASE));
    assertThat(claim.templateId()).isEqualTo("flow-1");
    assertThat(claim.phone()).isEqualTo(PHONE);
    assertThat(claim.payload()).containsEntry("propertyTitle", "Flat");
    assertThat(claim.toString()).doesNotContain("9876").doesNotContain("Flat");

    service.recordSent(claim, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(n.getSentAt()).isEqualTo(NOW);
  }

  @Test
  void transientFailuresBackOffExponentiallyThenFail() {
    Notification n = smsRow("ENQUIRY_RECEIVED");

    service.recordFailure(claim(n, NOW), "MSG91_HTTP_500", false, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    assertThat(n.getLastError()).isEqualTo("MSG91_HTTP_500");

    service.recordFailure(claim(n, NOW), "MSG91_HTTP_500", false, NOW);
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));

    service.recordFailure(claim(n, NOW), "MSG91_HTTP_500", false, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(n.getAttempts()).isEqualTo(3);
  }

  @Test
  void backoffIsCappedAtMax() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    for (int i = 0; i < 6; i++) {
      n.claim(NOW);
    }
    assertThat(service.backoff(n)).isEqualTo(Duration.ofMinutes(3));
  }

  @Test
  void permanentFailureFailsAtOnce() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    service.recordFailure(claim(n, NOW), "MSG91_REJECTED_PERMANENT", true, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(n.getAttempts()).isEqualTo(1);
  }

  @Test
  void releaseDoesNotCountTheAttempt() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    service.release(claim(n, NOW), NOW);
    assertThat(n.getAttempts()).isZero();
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
  }

  @Test
  void lostLeaseIsNotRecorded() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    SmsClaim claim = claim(n, NOW);
    SmsClaim stale =
        new SmsClaim(
            claim.id(),
            claim.version() + 1,
            claim.publicId(),
            PHONE,
            "flow-1",
            Map.of(),
            claim.leaseUntil());
    service.recordSent(stale, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
  }

  @Test
  void inAppSettlesAndUndeliverableRowsFailDuringClaim() {
    Notification inApp =
        new Notification(
            7L, NotificationChannel.IN_APP, "ENQUIRY_RECEIVED", null, Map.of(), NOW, null);
    Notification unknown = smsRow("GONE");
    Notification email =
        new Notification(
            7L, NotificationChannel.EMAIL, "ENQUIRY_RECEIVED", "a@b.c", Map.of(), NOW, null);
    when(repo.lockDue(NOW, 10)).thenReturn(List.of(inApp, unknown, email));

    Batch batch = service.claimDue(NOW);

    assertThat(batch.size()).isEqualTo(3);
    assertThat(batch.sms()).isEmpty();
    assertThat(inApp.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(inApp.getScheduledAt()).isEqualTo(NOW); // not leased: keeps its inbox position
    assertThat(inApp.getAttempts()).isZero();
    assertThat(unknown.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(unknown.getLastError()).isEqualTo("TEMPLATE_NOT_CONFIGURED");
    assertThat(email.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(email.getLastError()).isEqualTo("CHANNEL_NOT_SUPPORTED");
  }
}
