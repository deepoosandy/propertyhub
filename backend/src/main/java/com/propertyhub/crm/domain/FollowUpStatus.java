package com.propertyhub.crm.domain;

/** Follow-up state. MISSED is reserved for a backend job (not set yet). */
public enum FollowUpStatus {
  PENDING,
  DONE,
  MISSED,
  CANCELLED
}
