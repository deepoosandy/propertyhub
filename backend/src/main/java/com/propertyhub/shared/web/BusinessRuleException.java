package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Business rule violated (422). */
public class BusinessRuleException extends ApiException {

  public BusinessRuleException(String code, String detail) {
    super(HttpStatus.UNPROCESSABLE_ENTITY, code, detail);
  }
}
