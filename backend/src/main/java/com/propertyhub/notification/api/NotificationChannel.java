package com.propertyhub.notification.api;

/** Delivery channel. REQ-004: only SMS and IN_APP are delivered at launch. */
public enum NotificationChannel {
  SMS,
  EMAIL,
  PUSH,
  WHATSAPP,
  IN_APP
}
