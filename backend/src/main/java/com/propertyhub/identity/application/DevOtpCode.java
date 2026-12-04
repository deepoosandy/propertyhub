package com.propertyhub.identity.application;

/** Fixed OTP accepted in addition to the real one; exists only in the local profile. */
public record DevOtpCode(String code) {

  public boolean matches(String candidate) {
    return code != null && code.matches("^[0-9]{6}$") && code.equals(candidate);
  }
}
