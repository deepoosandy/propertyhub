package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.propertyhub.identity.domain.OtpPurpose;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IdentitySupportTest {

  @Test
  void otpCodesAreSixDigits() {
    OtpCodeGenerator generator = new OtpCodeGenerator();
    Set<String> codes = new HashSet<>();
    for (int i = 0; i < 200; i++) {
      String code = generator.generate();
      assertThat(code).matches("^[0-9]{6}$");
      codes.add(code);
    }
    assertThat(codes).hasSizeGreaterThan(150);
  }

  @Test
  void devCodeMatchesOnlyAValidConfiguredCode() {
    assertThat(new DevOtpCode("123456").matches("123456")).isTrue();
    assertThat(new DevOtpCode("123456").matches("654321")).isFalse();
    assertThat(new DevOtpCode("").matches("")).isFalse();
    assertThat(new DevOtpCode(null).matches(null)).isFalse();
    assertThat(new DevOtpCode("12ab56").matches("12ab56")).isFalse();
  }

  @Test
  void devCodeConfigReadsTheProperty() {
    IdentityProperties defaults = IdentityTestProperties.defaults();
    IdentityProperties withCode =
        new IdentityProperties(
            new IdentityProperties.Otp(
                defaults.otp().ttl(),
                defaults.otp().maxAttempts(),
                defaults.otp().resendAfter(),
                "246810"),
            defaults.refreshToken(),
            defaults.refreshCookie(),
            defaults.rateLimit());

    assertThat(new DevOtpCodeConfig().devOtpCode(withCode).matches("246810")).isTrue();
    assertThat(new DevOtpCodeConfig().devOtpCode(defaults).matches("246810")).isFalse();
  }

  @Test
  void loggingSenderDoesNotFail() {
    new LoggingOtpSender().send("+919876541234", "123456", OtpPurpose.LOGIN);
  }
}
