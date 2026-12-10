package com.propertyhub.identity.application;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Prod fails fast when {@code OTP_DEV_CODE} is set: a fixed OTP would let anyone sign in as any
 * phone. (Missing MSG91 or Razorpay keys already stop startup in their adapters.)
 */
@Component
@Profile("prod")
class ProdOtpDevCodeCheck implements InitializingBean {

  private final IdentityProperties properties;

  ProdOtpDevCodeCheck(IdentityProperties properties) {
    this.properties = properties;
  }

  @Override
  public void afterPropertiesSet() {
    requireNoDevCode(properties.otp().devCode());
  }

  static void requireNoDevCode(String devCode) {
    if (StringUtils.hasText(devCode)) {
      throw new IllegalStateException(
          "OTP_DEV_CODE must be empty in prod (fixed OTPs are for staging)");
    }
  }
}
