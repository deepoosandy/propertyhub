package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.OtpPurpose;

/**
 * Delivers an OTP to a phone. Local profile: {@link LoggingOtpSender}. A real SMS sender must be
 * provided for other profiles (the app fails to start without one).
 */
public interface OtpSender {

  void send(String phone, String code, OtpPurpose purpose);
}
