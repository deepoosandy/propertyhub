package com.propertyhub.shared.web;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/**
 * Builds Problem Details with the contract's extension members ({@code code}, {@code requestId}).
 */
public final class Problems {

  public static final String CODE = "code";
  public static final String REQUEST_ID = "requestId";
  public static final String ERRORS = "errors";

  private Problems() {}

  public static ProblemDetail of(HttpStatusCode status, String code, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    return decorate(problem, code);
  }

  public static ProblemDetail decorate(ProblemDetail problem, String code) {
    if (problem.getProperties() == null || !problem.getProperties().containsKey(CODE)) {
      problem.setProperty(CODE, code);
    }
    String requestId = MDC.get(RequestIdFilter.MDC_KEY);
    if (requestId != null) {
      problem.setProperty(REQUEST_ID, requestId);
    }
    return problem;
  }

  /** Fallback code derived from the HTTP status, e.g. 404 -> NOT_FOUND. */
  public static String defaultCode(HttpStatusCode status) {
    HttpStatus resolved = HttpStatus.resolve(status.value());
    return resolved == null ? "HTTP_" + status.value() : resolved.name();
  }
}
