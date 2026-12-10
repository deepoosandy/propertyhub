package com.propertyhub.identity.application;

import com.propertyhub.shared.config.SmsMode;
import com.propertyhub.shared.util.PhoneMasking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Staging without MSG91 credentials sends no OTP SMS (see {@link SmsMode}); testers sign in with
 * the fixed {@code OTP_DEV_CODE}. The generated code is never logged.
 */
@Configuration(proxyBeanMethods = false)
@Profile("staging")
@Conditional(SmsMode.LoggedOnStaging.class)
class StagingOtpSenderConfig {

  private static final Logger log = LoggerFactory.getLogger(StagingOtpSenderConfig.class);

  @Bean
  OtpSender stagingOtpSender() {
    return (phone, code, purpose) ->
        log.info(
            "event=otp_sms_skipped phone={} purpose={} detail=staging without MSG91, use OTP_DEV_CODE",
            PhoneMasking.mask(phone),
            purpose);
  }
}
