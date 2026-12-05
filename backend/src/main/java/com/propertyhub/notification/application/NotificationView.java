package com.propertyhub.notification.application;

import com.propertyhub.notification.api.NotificationTarget;
import java.time.Instant;

/**
 * Contract schema {@code Notification}: one in-app item with rendered text. {@code createdAt} is
 * when the item became visible ({@code scheduled_at}); {@code target} is null when it links
 * nowhere.
 */
public record NotificationView(
    String id,
    String type,
    String title,
    String body,
    boolean read,
    Instant createdAt,
    Instant readAt,
    NotificationTarget target) {}
