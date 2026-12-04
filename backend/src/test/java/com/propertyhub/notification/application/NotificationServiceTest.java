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
  private final NotificationService service =
      new NotificationService(
          repo,
          new NotificationTemplateCatalog(
              new NotificationProperties(
                  Map.of("FOLLOW_UP_DUE", new Template("Follow-up", "{leadName}", "")), null)),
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
  void futureInAppItemWaitsForTheDispatcher() {
    Instant later = NOW.plus(Duration.ofHours(2));
    service.enqueue(NotificationRequest.inApp(5L, "FOLLOW_UP_DUE", Map.of(), later));
    Notification n = saved();
    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
    assertThat(n.getScheduledAt()).isEqualTo(later);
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
                    null, NotificationChannel.IN_APP, "FOLLOW_UP_DUE", null, null, null)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            service.enqueue(
                new NotificationRequest(
                    5L, NotificationChannel.EMAIL, "FOLLOW_UP_DUE", "a@b.c", null, null)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("not supported");
    verify(repo, never()).save(any());
  }

  @Test
  void markReadOfAnotherUsersItemIsNotFound() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.of(5L));
    when(repo.findInboxItem("01OTHER", 5L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.markRead(CALLER, "01OTHER"))
        .isInstanceOfSatisfying(
            NotFoundException.class,
            e -> assertThat(e.getCode()).isEqualTo("NOTIFICATION_NOT_FOUND"));
  }

  @Test
  void markReadKeepsTheFirstReadTime() {
    Notification n =
        new Notification(5L, NotificationChannel.IN_APP, "FOLLOW_UP_DUE", null, Map.of(), NOW);
    n.markRead(NOW.minusSeconds(60));
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.of(5L));
    when(repo.findInboxItem("01ID", 5L)).thenReturn(Optional.of(n));
    service.markRead(CALLER, "01ID");
    assertThat(n.getReadAt()).isEqualTo(NOW.minusSeconds(60));
  }

  @Test
  void inactiveCallerIsUnauthorized() {
    when(identity.findActiveUserId("01CALLER")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.unreadCount(CALLER)).isInstanceOf(UnauthorizedException.class);
  }
}
