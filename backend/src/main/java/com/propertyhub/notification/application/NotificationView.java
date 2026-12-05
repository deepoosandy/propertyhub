package com.propertyhub.notification.application;

import java.time.Instant;

/** Contract schema {@code Notification}: one in-app item with rendered text. */
public record NotificationView(
    String id,
    String type,
    String title,
    String body,
    boolean read,
    Instant createdAt,
    Instant readAt) {}
