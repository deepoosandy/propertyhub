package com.propertyhub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class BrokerProfileTest {

  private static final Instant T1 = Instant.parse("2026-12-01T00:00:00Z");
  private static final Instant T2 = Instant.parse("2026-12-02T00:00:00Z");
  private static final Instant T3 = Instant.parse("2026-12-03T00:00:00Z");

  @Test
  void onlyEnteringPendingStampsTheRequestTime() {
    BrokerProfile profile = BrokerProfile.create(1L);
    profile.requestVerification(T1);
    assertThat(profile.getVerificationStatus()).isEqualTo(VerificationStatus.PENDING);
    assertThat(profile.getVerificationRequestedAt()).isEqualTo(T1);

    profile.update("Agency", null, null, List.of(1L), 3, "new bio");
    profile.requestVerification(T2);
    assertThat(profile.getVerificationRequestedAt()).isEqualTo(T1);

    profile.reject();
    profile.requestVerification(T3);
    assertThat(profile.getVerificationRequestedAt()).isEqualTo(T3);
  }

  @Test
  void verifiedProfileStaysVerified() {
    BrokerProfile profile = BrokerProfile.create(1L);
    profile.requestVerification(T1);
    profile.verify(T2);
    profile.requestVerification(T3);
    assertThat(profile.getVerificationStatus()).isEqualTo(VerificationStatus.VERIFIED);
    assertThat(profile.getVerificationRequestedAt()).isEqualTo(T1);
  }
}
