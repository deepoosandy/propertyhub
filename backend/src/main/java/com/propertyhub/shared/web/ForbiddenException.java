package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Authenticated but not allowed (403). */
public class ForbiddenException extends ApiException {

  public ForbiddenException(String code, String detail) {
    super(HttpStatus.FORBIDDEN, code, detail);
  }
}
