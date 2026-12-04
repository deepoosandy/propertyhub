package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Invalid request input (400). */
public class BadRequestException extends ApiException {

  public BadRequestException(String code, String detail) {
    super(HttpStatus.BAD_REQUEST, code, detail);
  }
}
