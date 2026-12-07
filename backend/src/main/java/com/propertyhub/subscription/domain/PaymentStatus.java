package com.propertyhub.subscription.domain;

public enum PaymentStatus {
  CREATED,
  PAID,
  FAILED,
  /**
   * Captured but not applied: the upgrade credit it relied on was gone at activation (REQ-005 r8).
   * The admin refunds it by hand.
   */
  REFUND_DUE
}
