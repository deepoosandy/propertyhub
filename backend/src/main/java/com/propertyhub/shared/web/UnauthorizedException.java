package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Missing or invalid credentials (401). */
public class UnauthorizedException extends ApiException {

  public UnauthorizedException(String code, String detail) {
    super(HttpStatus.UNAUTHORIZED, code, detail);
  }
}
