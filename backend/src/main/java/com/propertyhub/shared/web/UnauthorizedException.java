package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Missing or invalid credentials (401). */
public class UnauthorizedException extends ApiException {

  /** Generic code when no (valid) caller is present. */
  public static final String UNAUTHORIZED = "UNAUTHORIZED";

  /** {@code UNAUTHORIZED}, "Authentication required". */
  public static UnauthorizedException authenticationRequired() {
    return new UnauthorizedException(UNAUTHORIZED, "Authentication required");
  }

  public UnauthorizedException(String code, String detail) {
    super(HttpStatus.UNAUTHORIZED, code, detail);
  }
}
