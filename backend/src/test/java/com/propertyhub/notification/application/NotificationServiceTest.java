package com.propertyhub.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.notification.api.NotificationChannel;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.notification.application.NotificationProperties.Template;
import com.propertyhub.notification.domain.Notification;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.notification.domain.NotificationStatus;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.UnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NotificationServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");
  private static final CurrentUser CALLER = new CurrentUser("01CALLER", Set.of("USER"));

  private final NotificationRepository repo = mock(NotificationRepository.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final NotificationProperties props =
      new NotificationProperties(
          Map.of(
              "FOLLOW_UP_DUE", new Template("Follow-up", "{leadName}", ""),
              "ENQUIRY_RECEIVED", new Template("New enquiry", "{buyerName}", "")),
          null,
          10);
  private final NotificationService service =
      new NotificationService(
          repo,
          new NotificationTemplateCatalog(props),
          props,
          identity,
          Clock.fixed(NOW, ZoneOffset.UTC));

  private Notification saved() {
    ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
    verify(repo).save(captor.capture());
    return captor.getValue();
  }

  @Test
  void dueInAppItemIsStoredAsSent() {
    String id =
        service.enqueue(
            NotificationRequest.inApp(5L, "FOLLOW_UP_DUE", Map.of("leadName", "R"), null));
    Notification n = saved();
    assertThat(n.getPublicId()).isEqualTo(id);
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(n.getScheduledAt()).isEqualTo(NOW);
    assertThat(n.getRecipient()).isNull();
  }

  @Test
  void futureInAppItemIsStoredSentAndKeepsItsScheduledTime() {
    Instant later = NOW.plus(Duration.ofHours(2));
    service.enqueue(NotificationRequest.inApp(5L, "FOLLOW_UP_DUE", Map.of(), later));
    Notification n = saved();
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.SENT);
    assertThat(n.getScheduledAt()).isEqualTo(later);
    assertThat(n.getSentAt()).isEqualTo(later);
  }

  @Test
  void smsVariablesAreCappedButInAppKeepsFullValues() {
    Map<String, String> payload =
        Map.of("buyerName", "Asha", "propertyTitle", "3 BHK villa in Gomti");
    service.enqueue(NotificationRequest.sms(5L, "+919876543210", "ENQUIRY_RECEIVED", payload));
    assertThat(saved().getPayload())
        .containsEntry("buyerName", "Asha")
        .containsEntry("propertyTitle", "3 BHK vil…");
    org.mockito.Mockito.clearInvocations(repo);
    service.enqueue(NotificationRequest.inApp(5L, "ENQUIRY_RECEIVED", payload, null));
    assertThat(saved().getPayload()).isEqualTo(payload);
  }

  @Test
  void inAppTargetIsStoredAndSmsTargetIgnored() {
    NotificationTarget lead = NotificationTarget.lead("01KAAAAAAAAAAAAAAAAAAAAAAA");
    service.enqueue(NotificationRequest.inApp(5L, "FOLLOW_UP_DUE", Map.of(), null, lead));
    assertThat(saved().getTarget()).isEqualTo(lead);
  }

  @Test
  void smsIsPendingUntilDispatched() {
    service.enqueue(NotificationRequest.sms(null, "+919876543210", "FOLLOW_UP_DUE", Map.of()));
    Notification n = saved();
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
    assertThat(n.getRecipient()).isEqualTo("+919876543210");
    assertThat(n.getUserId()).isNull();
  }

  @Test
  void rejectsInvalidRequests() {
    assertThatThrownBy(
            () -> service.enqueue(NotificationRequest.inApp(5L, "UNKNOWN", Map.of(), null)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> service.enqueue(NotificationRequest.sms(5L, "98765", "FOLLOW_UP_DUE", Map.of())))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            service.enqueue(
                new NotificationRequest(
                    null, NotificationChannel.IN_APP, "FOLLOW_UP_DUE", null, null, null, null)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            service.enqueue(
                new NotificationRequest(
                    5L, NotificationChannel.EMAIL, "FOLLOW_UP_DUE", "a@b.c", null, null, null)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("not supported");
    verify(repo, never()).save(any());
  }

  @Test
  void markReadOfAnotherUsersItemIsNotFound() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.of(5L));
    when(repo.findInboxItemId("01OTHER", 5L, NOW)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.markRead(CALLER, "01OTHER"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getCode()).isEqualTo("NOTIFICATION_NOT_FOUND"));
    verify(repo, never()).markRead(any(), any());
  }

  @Test
  void markReadUpdatesByIdAndAnAlreadyReadItemIsANoOp() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.of(5L));
    when(repo.findInboxItemId("01ID", 5L, NOW)).thenReturn(Optional.of(42L));
    when(repo.markRead(java.util.List.of(42L), NOW)).thenReturn(0);
    service.markRead(CALLER, "01ID");
    verify(repo).markRead(java.util.List.of(42L), NOW);
  }

  @Test
  void readAllUpdatesInChunks() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.of(5L));
    java.util.List<Long> ids = java.util.stream.LongStream.rangeClosed(1, 1200).boxed().toList();
    when(repo.findUnreadIds(5L, NOW)).thenReturn(ids);
    when(repo.markRead(any(), any()))
        .thenAnswer(inv -> ((java.util.List<?>) inv.getArgument(0)).size());
    assertThat(service.markAllRead(CALLER)).isEqualTo(1200);
    verify(repo, org.mockito.Mockito.times(3)).markRead(any(), any());
  }

  @Test
  void inactiveCallerIsUnauthorized() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.unreadCount(CALLER)).isInstanceOf(UnauthorizedException.class);
  }
}
