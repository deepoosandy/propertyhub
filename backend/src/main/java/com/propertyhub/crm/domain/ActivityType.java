package com.propertyhub.crm.domain;

/** Kind of entry on a lead's timeline. */
public enum ActivityType {
  NOTE,
  CALL,
  WHATSAPP,
  SMS,
  EMAIL,
  STAGE_CHANGE,
  VISIT,
  FOLLOW_UP;

  /** Types a user may log by hand (contract activity input). */
  public boolean isManual() {
    return this == NOTE || this == CALL || this == WHATSAPP || this == SMS || this == EMAIL;
  }
}
