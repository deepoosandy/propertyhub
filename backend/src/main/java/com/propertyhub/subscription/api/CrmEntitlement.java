package com.propertyhub.subscription.api;

/**
 * Whether a user may use the broker CRM (REQ-003 rule 1), and why not.
 *
 * @param brokerVerificationStatus the broker profile's status ({@code UNVERIFIED}, {@code PENDING},
 *     {@code VERIFIED}, {@code REJECTED}); null when the user has no broker profile
 */
public record CrmEntitlement(Decision decision, String brokerVerificationStatus) {

  public enum Decision {
    GRANTED,
    /** Not a broker (or an inactive account). */
    NOT_BROKER,
    /** A broker whose profile is not VERIFIED. */
    BROKER_NOT_VERIFIED,
    /** A VERIFIED broker whose effective plan has {@code crm_enabled} off (REQ-005). */
    PLAN_WITHOUT_CRM
  }

  public boolean granted() {
    return decision == Decision.GRANTED;
  }
}
