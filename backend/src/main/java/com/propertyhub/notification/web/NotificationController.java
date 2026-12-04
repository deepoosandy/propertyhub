package com.propertyhub.notification.web;

import com.propertyhub.notification.application.NotificationService;
import com.propertyhub.notification.application.NotificationView;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's in-app notifications (bell icon, REQ-004). Authenticated users only. */
@RestController
public class NotificationController {

  private static final String ULID = "^[0-9A-HJKMNP-TV-Z]{26}$";
  private static final String BASE = ApiPaths.BASE + "/me/notifications";

  private final NotificationService notifications;

  public NotificationController(NotificationService notifications) {
    this.notifications = notifications;
  }

  @GetMapping(BASE)
  public PageResponse<NotificationView> list(
      CurrentUser user,
      @RequestParam(defaultValue = "false") boolean unreadOnly,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return notifications.inbox(user, unreadOnly, page, size);
  }

  @GetMapping(BASE + "/unread-count")
  public UnreadCount unreadCount(CurrentUser user) {
    return new UnreadCount(notifications.unreadCount(user));
  }

  @PostMapping(BASE + "/{publicId}/read")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void markRead(CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    notifications.markRead(user, publicId);
  }

  @PostMapping(BASE + "/read-all")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void markAllRead(CurrentUser user) {
    notifications.markAllRead(user);
  }

  /** Contract schema {@code NotificationUnreadCount}. */
  public record UnreadCount(long count) {}
}
