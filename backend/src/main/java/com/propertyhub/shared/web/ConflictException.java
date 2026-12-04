package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Duplicate or stale state (409). */
public class ConflictException extends ApiException {

  public ConflictException(String code, String detail) {
    super(HttpStatus.CONFLICT, code, detail);
  }
}
