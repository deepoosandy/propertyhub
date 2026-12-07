package com.propertyhub.crm.application;

import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.UnauthorizedException;
import com.propertyhub.subscription.api.CrmEntitlement;
import com.propertyhub.subscription.api.EntitlementApi;
import org.springframework.stereotype.Component;

/**
 * The CRM gate (REQ-003 r1): every {@code /crm/*} call resolves the caller and asks the entitlement
 * check (subscription module), using current DB roles and verification, not the token.
 */
@Component
public class CrmAccess {

  /** Problem member carrying the broker's verification status on CRM_BROKER_NOT_VERIFIED. */
  public static final String VERIFICATION_STATUS = "verificationStatus";

  private final IdentityApi identity;
  private final EntitlementApi entitlements;

  public CrmAccess(IdentityApi identity, EntitlementApi entitlements) {
    this.identity = identity;
    this.entitlements = entitlements;
  }

  /** Internal id of the entitled broker; 401 for an unknown/inactive user, 403 otherwise. */
  public long requireBroker(CurrentUser caller) {
    long userId =
        identity
            .findActiveUserId(caller.publicId())
            .orElseThrow(
                () -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
    CrmEntitlement entitlement = entitlements.crmEntitlement(userId);
    switch (entitlement.decision()) {
      case GRANTED -> {
        return userId;
      }
      case BROKER_NOT_VERIFIED -> {
        ApiException e =
            new ForbiddenException(
                CrmErrors.CRM_BROKER_NOT_VERIFIED, "The CRM is available to verified brokers");
        throw e.withProperty(
            VERIFICATION_STATUS,
            entitlement.brokerVerificationStatus() == null
                ? "UNVERIFIED"
                : entitlement.brokerVerificationStatus());
      }
      // NOT_BROKER and PLAN_WITHOUT_CRM (verified broker whose plan has crm_enabled off)
      default ->
          throw new ForbiddenException(
              CrmErrors.CRM_ACCESS_DENIED, "The CRM is not available to this account");
    }
  }
}
