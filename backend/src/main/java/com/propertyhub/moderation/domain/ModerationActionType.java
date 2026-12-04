package com.propertyhub.moderation.domain;

/** Contract {@code ModerationDecision.action}; stored in {@code moderation_actions.action}. */
public enum ModerationActionType {
  APPROVE,
  REJECT,
  SUSPEND,
  REINSTATE,
  VERIFY
}
