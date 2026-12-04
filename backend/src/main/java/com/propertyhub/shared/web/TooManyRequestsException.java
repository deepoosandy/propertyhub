package com.propertyhub.shared.web;

import org.springframework.http.HttpStatus;

/** Rate limited (429); rendered with a {@code Retry-After} header. */
public class TooManyRequestsException extends ApiException {

  private final long retryAfterSeconds;

  public TooManyRequestsException(String code, String detail, long retryAfterSeconds) {
    super(HttpStatus.TOO_MANY_REQUESTS, code, detail);
    this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
  }

  public long getRetryAfterSeconds() {
    return retryAfterSeconds;
  }
}
