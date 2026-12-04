package com.propertyhub.moderation.domain;

/** Stable Problem Details codes of the moderation module. */
public final class ModerationErrors {

  /** REJECT/SUSPEND without {@code reasonCode}. */
  public static final String REASON_CODE_REQUIRED = "REASON_CODE_REQUIRED";

  /** {@code reasonCode} not in {@code app.moderation.rejection-reasons}. */
  public static final String INVALID_REASON_CODE = "INVALID_REASON_CODE";

  /** Action that does not apply to the target (e.g. VERIFY on a listing). */
  public static final String ACTION_NOT_APPLICABLE = "ACTION_NOT_APPLICABLE";

  /** A moderator/admin deciding on their own listing or broker profile (REQ-002 rule 8). */
  public static final String SELF_MODERATION_NOT_ALLOWED = "SELF_MODERATION_NOT_ALLOWED";

  private ModerationErrors() {}
}
