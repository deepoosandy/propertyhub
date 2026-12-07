package com.propertyhub.subscription.domain;

/** Lifecycle of a purchase (REQ-005 r7): switched on only once the payment is confirmed. */
public enum SubscriptionStatus {
  PENDING_PAYMENT,
  ACTIVE,
  /** A lower plan bought while a higher paid plan runs: starts when that one ends. */
  SCHEDULED,
  EXPIRED,
  /** Never paid, or a paid extension superseded by an upgrade (its value was credited). */
  CANCELLED
}
