package com.propertyhub.subscription.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.subscription.api.CrmEntitlement;
import com.propertyhub.subscription.api.CrmEntitlement.Decision;
import com.propertyhub.subscription.api.EntitlementApi;
import org.springframework.stereotype.Service;

/**
 * Launch rule (REQ-003 r1): every VERIFIED broker gets the full CRM for free. No plan tables yet;
 * plan limits (milestone 7) plug in here.
 */
@Service
public class EntitlementService implements EntitlementApi {

  private final IdentityApi identity;

  public EntitlementService(IdentityApi identity) {
    this.identity = identity;
  }

  @Override
  public CrmEntitlement crmEntitlement(long userId) {
    UserRef user = identity.findUser(userId).orElse(null);
    if (user == null || !user.active() || !user.hasRole(UserRef.ROLE_BROKER)) {
      return new CrmEntitlement(
          Decision.NOT_BROKER, user == null ? null : user.brokerVerificationStatus());
    }
    if (!user.isVerifiedBroker()) {
      return new CrmEntitlement(Decision.BROKER_NOT_VERIFIED, user.brokerVerificationStatus());
    }
    return new CrmEntitlement(Decision.GRANTED, user.brokerVerificationStatus());
  }
}
