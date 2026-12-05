package com.propertyhub.shared.web;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Base for typed errors rendered as RFC 9457 Problem Details with a stable {@code code}. */
public abstract class ApiException extends RuntimeException {

  private final HttpStatus status;
  private final String code;
  private final Map<String, Object> properties = new LinkedHashMap<>();

  protected ApiException(HttpStatus status, String code, String detail) {
    super(detail);
    this.status = status;
    this.code = code;
  }

  public HttpStatus getStatus() {
    return status;
  }

  public String getCode() {
    return code;
  }

  /**
   * Adds an extension member to the Problem Details (e.g. the id of the conflicting resource).
   * Never put secrets or personal data here.
   */
  public ApiException withProperty(String name, Object value) {
    properties.put(name, value);
    return this;
  }

  public Map<String, Object> getProperties() {
    return Map.copyOf(properties);
  }
}
