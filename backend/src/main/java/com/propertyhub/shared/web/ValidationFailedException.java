package com.propertyhub.shared.web;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * Input rule checked in code rather than by a constraint annotation; rendered like annotation
 * failures (400 {@code VALIDATION_FAILED} with {@code errors}).
 */
public class ValidationFailedException extends ApiException {

  private final List<FieldError> errors;

  public ValidationFailedException(String field, String code, String message) {
    super(HttpStatus.BAD_REQUEST, GlobalExceptionHandler.VALIDATION_FAILED, message);
    this.errors = List.of(new FieldError(field, code, message));
  }

  public List<FieldError> getErrors() {
    return errors;
  }
}
