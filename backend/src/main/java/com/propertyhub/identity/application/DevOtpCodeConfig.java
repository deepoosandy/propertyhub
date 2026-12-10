package com.propertyhub.identity.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * The dev OTP bean is registered only in the {@code local} and {@code staging} profiles (prod
 * refuses a dev code: {@link ProdOtpDevCodeCheck}).
 */
@Configuration(proxyBeanMethods = false)
@Profile("local | staging")
public class DevOtpCodeConfig {

  private static final Logger log = LoggerFactory.getLogger(DevOtpCodeConfig.class);

  @Bean
  public DevOtpCode devOtpCode(IdentityProperties properties) {
    DevOtpCode devCode = new DevOtpCode(properties.otp().devCode());
    if (devCode.matches(devCode.code())) {
      log.warn("event=dev_otp_enabled detail=fixed OTP accepted (local or staging profile only)");
    }
    return devCode;
  }
}
