package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.OtpPurpose;
import com.propertyhub.shared.util.PhoneMasking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Local development only: writes the OTP to the log instead of sending an SMS. */
@Component
@Profile("local")
public class LoggingOtpSender implements OtpSender {

  private static final Logger log = LoggerFactory.getLogger(LoggingOtpSender.class);

  @Override
  public void send(String phone, String code, OtpPurpose purpose) {
    log.info(
        "event=otp_fake_sms phone={} purpose={} code={} (local profile only)",
        PhoneMasking.mask(phone),
        purpose,
        code);
  }
}
