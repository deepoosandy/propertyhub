package com.propertyhub.identity.application;

import com.propertyhub.shared.web.ApiException;
import org.springframework.http.HttpStatus;

/** The SMS provider could not deliver the OTP (503); the OTP challenge is rolled back. */
public class OtpDeliveryException extends ApiException {

  public OtpDeliveryException() {
    super(
        HttpStatus.SERVICE_UNAVAILABLE,
        "OTP_DELIVERY_FAILED",
        "Could not send the OTP right now. Please try again shortly.");
  }
}
