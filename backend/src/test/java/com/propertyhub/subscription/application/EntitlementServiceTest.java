package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserRef;
import com.propertyhub.subscription.api.CrmEntitlement.Decision;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EntitlementServiceTest {

  private final IdentityApi identity = mock(IdentityApi.class);
  private final EntitlementService service = new EntitlementService(identity);

  private void user(boolean active, Set<String> roles, String status) {
    when(identity.findUser(5L))
        .thenReturn(Optional.of(new UserRef(5L, "01U", "U", active, roles, status, null)));
  }

  @Test
  void verifiedActiveBrokerIsGranted() {
    user(true, Set.of("USER", "BROKER"), "VERIFIED");
    assertThat(service.crmEntitlement(5L).decision()).isEqualTo(Decision.GRANTED);
    assertThat(service.hasCrmAccess(5L)).isTrue();
  }

  @Test
  void unverifiedBrokerGetsItsStatus() {
    user(true, Set.of("BROKER"), "REJECTED");
    var e = service.crmEntitlement(5L);
    assertThat(e.decision()).isEqualTo(Decision.BROKER_NOT_VERIFIED);
    assertThat(e.brokerVerificationStatus()).isEqualTo("REJECTED");
  }

  @Test
  void ownersInactiveAndUnknownUsersAreNotBrokers() {
    user(true, Set.of("USER"), null);
    assertThat(service.crmEntitlement(5L).decision()).isEqualTo(Decision.NOT_BROKER);
    user(false, Set.of("BROKER"), "VERIFIED");
    assertThat(service.crmEntitlement(5L).decision()).isEqualTo(Decision.NOT_BROKER);
    when(identity.findUser(6L)).thenReturn(Optional.empty());
    assertThat(service.hasCrmAccess(6L)).isFalse();
  }
}
