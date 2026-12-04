package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Resource does not exist or is not visible (404). */
public class NotFoundException extends ApiException {

  public NotFoundException(String code, String detail) {
    super(HttpStatus.NOT_FOUND, code, detail);
  }
}
