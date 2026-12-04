package com.propertyhub.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.application.NotificationProperties.Dispatcher;
import com.propertyhub.notification.application.NotificationProperties.Template;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.notification.domain.NotificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationDeliveryServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
  private static final String PHONE = "+919876543210";

  private final NotificationRepository repo = mock(NotificationRepository.class);
  private final SmsSender sms = mock(SmsSender.class);
  private final NotificationProperties props =
      new NotificationProperties(
          Map.of("ENQUIRY_RECEIVED", new Template("t", "b", "flow-1")),
          new Dispatcher(10, 3, Duration.ofMinutes(1), Duration.ofMinutes(3)));
  private final NotificationDeliveryService service =
      new NotificationDeliveryService(repo, new NotificationTemplateCatalog(props), sms, props);

  private static Notification smsRow(String template) {
    return new Notification(
        7L, NotificationChannel.SMS, template, PHONE, Map.of("propertyTitle", "Flat"), NOW);
  }

  @Test
  void sendsDueSmsWithTemplateIdAndPayload() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    when(repo.lockDue(NOW, 10)).thenReturn(List.of(n));

    assertThat(service.deliverDue(NOW)).isEqualTo(1);

    verify(sms).send(PHONE, "flow-1", Map.of("propertyTitle", "Flat"));
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(n.getSentAt()).isEqualTo(NOW);
    assertThat(n.getAttempts()).isEqualTo(1);
  }

  @Test
  void transientFailuresBackOffExponentiallyThenFail() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    doThrow(new SmsDeliveryException("MSG91_HTTP_500", false))
        .when(sms)
        .send(anyString(), anyString(), anyMap());

    service.deliver(n, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    assertThat(n.getLastError()).isEqualTo("MSG91_HTTP_500");

    service.deliver(n, NOW);
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));

    service.deliver(n, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(n.getAttempts()).isEqualTo(3);
    assertThat(n.getLastError()).isEqualTo("MSG91_HTTP_500").doesNotContain("9876");
  }

  @Test
  void backoffIsCappedAtMax() {
    NotificationProperties many =
        new NotificationProperties(
            props.templates(),
            new Dispatcher(10, 10, Duration.ofMinutes(1), Duration.ofMinutes(3)));
    NotificationDeliveryService svc =
        new NotificationDeliveryService(repo, new NotificationTemplateCatalog(many), sms, many);
    Notification n = smsRow("ENQUIRY_RECEIVED");
    doThrow(new SmsDeliveryException("MSG91_UNREACHABLE", false))
        .when(sms)
        .send(anyString(), anyString(), anyMap());
    for (int i = 0; i < 5; i++) {
      svc.deliver(n, NOW);
    }
    assertThat(n.getScheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(3)));
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
  }

  @Test
  void permanentFailureFailsAtOnce() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    doThrow(new SmsDeliveryException("SMS_TEMPLATE_NOT_CONFIGURED", true))
        .when(sms)
        .send(anyString(), any(), anyMap());

    service.deliver(n, NOW);

    assertThat(n.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(n.getAttempts()).isEqualTo(1);
    assertThat(n.getLastError()).isEqualTo("SMS_TEMPLATE_NOT_CONFIGURED");
  }

  @Test
  void unexpectedErrorsStoreOnlyTheExceptionType() {
    Notification n = smsRow("ENQUIRY_RECEIVED");
    doThrow(new IllegalStateException("boom for " + PHONE))
        .when(sms)
        .send(anyString(), anyString(), anyMap());

    service.deliver(n, NOW);

    assertThat(n.getLastError()).isEqualTo("UNEXPECTED_ERROR IllegalStateException");
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
  }

  @Test
  void unknownTemplateAndUnsupportedChannelsFailWithoutSending() {
    Notification unknown = smsRow("GONE");
    service.deliver(unknown, NOW);
    assertThat(unknown.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(unknown.getLastError()).isEqualTo("TEMPLATE_NOT_CONFIGURED");

    Notification email =
        new Notification(7L, NotificationChannel.EMAIL, "ENQUIRY_RECEIVED", "a@b.c", Map.of(), NOW);
    service.deliver(email, NOW);
    assertThat(email.getStatus()).isEqualTo(NotificationStatus.FAILED);
    assertThat(email.getLastError()).isEqualTo("CHANNEL_NOT_SUPPORTED");
    verifyNoInteractions(sms);
  }

  @Test
  void scheduledInAppItemsBecomeSent() {
    Notification n =
        new Notification(7L, NotificationChannel.IN_APP, "ENQUIRY_RECEIVED", null, Map.of(), NOW);
    service.deliver(n, NOW);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
    verifyNoInteractions(sms);
  }

  @Test
  void dispatcherRunsBatchesUntilAShortOne() {
    NotificationDeliveryService delivery = mock(NotificationDeliveryService.class);
    when(delivery.deliverDue(eq(NOW))).thenReturn(10, 10, 4);
    NotificationDispatcher dispatcher =
        new NotificationDispatcher(
            delivery, props, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
    assertThat(dispatcher.run()).isEqualTo(24);
  }

  @Test
  void dispatcherStopsAfterMaxBatches() {
    NotificationDeliveryService delivery = mock(NotificationDeliveryService.class);
    when(delivery.deliverDue(eq(NOW))).thenReturn(10);
    NotificationDispatcher dispatcher =
        new NotificationDispatcher(
            delivery, props, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
    assertThat(dispatcher.run()).isEqualTo(10 * NotificationDispatcher.MAX_BATCHES_PER_RUN);
  }
}
