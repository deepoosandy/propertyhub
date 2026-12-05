package com.propertyhub.shared.web;

import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PessimisticLockException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.hibernate.StaleStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Renders every error as RFC 9457 Problem Details with a stable {@code code}. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  public static final String VALIDATION_FAILED = "VALIDATION_FAILED";

  /**
   * Multipart size limit hit. Image upload is the only multipart endpoint, so this uses the same
   * code as the media module's own size check (one code per contract).
   */
  public static final String UPLOAD_TOO_LARGE = "MEDIA_TOO_LARGE";

  /** Optimistic locking failure: the resource changed since the client read it. */
  public static final String VERSION_CONFLICT = "VERSION_CONFLICT";

  public static final String CONCURRENT_UPDATE = "CONCURRENT_UPDATE";

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(ApiException.class)
  public ResponseEntity<ProblemDetail> handleApi(ApiException ex) {
    ProblemDetail body = Problems.of(ex.getStatus(), ex.getCode(), ex.getMessage());
    ex.getProperties().forEach(body::setProperty);
    if (ex instanceof ValidationFailedException invalid) {
      body.setProperty(Problems.ERRORS, invalid.getErrors());
    }
    HttpHeaders headers = new HttpHeaders();
    if (ex instanceof TooManyRequestsException tooMany) {
      headers.set(HttpHeaders.RETRY_AFTER, Long.toString(tooMany.getRetryAfterSeconds()));
    }
    return ResponseEntity.status(ex.getStatus()).headers(headers).body(body);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
    List<FieldError> errors =
        ex.getConstraintViolations().stream()
            .map(v ->
                new FieldError(
                    lastNode(v.getPropertyPath().toString()),
                    toCode(
                        v.getConstraintDescriptor()
                            .getAnnotation()
                            .annotationType()
                            .getSimpleName()),
                    v.getMessage()))
            .toList();
    return validationProblem(errors);
  }

  /** Concurrent update detected at flush (JPA version check). */
  @ExceptionHandler({
    OptimisticLockingFailureException.class,
    OptimisticLockException.class,
    StaleStateException.class
  })
  public ResponseEntity<ProblemDetail> handleOptimisticLock(Exception ex) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(
            Problems.of(
                HttpStatus.CONFLICT,
                VERSION_CONFLICT,
                "The resource was changed by someone else; reload it and try again"));
  }

  /**
   * A row lock could not be taken (lock wait timeout, deadlock victim): nothing was written, the
   * same request may simply be sent again.
   */
  @ExceptionHandler({
    PessimisticLockingFailureException.class,
    PessimisticLockException.class,
    LockTimeoutException.class
  })
  public ResponseEntity<ProblemDetail> handlePessimisticLock(Exception ex) {
    log.warn("event=lock_failure type={}", ex.getClass().getSimpleName());
    ProblemDetail problem =
        Problems.of(
            HttpStatus.CONFLICT,
            CONCURRENT_UPDATE,
            "Someone else is changing this right now; try again in a moment");
    problem.setProperty("retryable", true);
    return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(Problems.of(HttpStatus.FORBIDDEN, "FORBIDDEN", "Not allowed"));
  }

  @ExceptionHandler(AuthenticationException.class)
  public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(
            Problems.of(
                HttpStatus.UNAUTHORIZED,
                UnauthorizedException.UNAUTHORIZED,
                "Authentication required"));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
    log.error("event=unhandled_exception type={}", ex.getClass().getName(), ex);
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(
            Problems.of(
                HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected server error"));
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldError> errors =
        ex.getBindingResult().getAllErrors().stream().map(this::toFieldError).toList();
    return asObject(validationProblem(errors));
  }

  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldError> errors =
        ex.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        new FieldError(
                            result.getMethodParameter().getParameterName(),
                            toCode(constraintName(error.getCodes())),
                            error.getDefaultMessage())))
            .toList();
    return asObject(validationProblem(errors));
  }

  /** Unparseable query/path value (number, enum, ...): same shape as constraint failures. */
  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    String field =
        ex instanceof MethodArgumentTypeMismatchException arg
            ? arg.getName()
            : ex.getPropertyName();
    return asObject(
        validationProblem(
            List.of(new FieldError(field, "TYPE_MISMATCH", "Value has the wrong type or format"))));
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestParameter(
      MissingServletRequestParameterException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return asObject(
        validationProblem(
            List.of(new FieldError(ex.getParameterName(), "REQUIRED", "Parameter is required"))));
  }

  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return asObject(
        ResponseEntity.badRequest()
            .body(
                Problems.of(
                    HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Request body is not readable")));
  }

  /** Multipart upload over {@code spring.servlet.multipart.max-file-size}/max-request-size. */
  @Override
  protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
      MaxUploadSizeExceededException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return asObject(
        ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
            .body(
                Problems.of(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    UPLOAD_TOO_LARGE,
                    "The upload exceeds the maximum allowed size")));
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    ProblemDetail problem =
        body instanceof ProblemDetail pd
            ? pd
            : ProblemDetail.forStatusAndDetail(statusCode, ex.getMessage());
    Problems.decorate(problem, Problems.defaultCode(statusCode));
    return super.handleExceptionInternal(ex, problem, headers, statusCode, request);
  }

  private static ResponseEntity<ProblemDetail> validationProblem(List<FieldError> errors) {
    ProblemDetail body =
        Problems.of(HttpStatus.BAD_REQUEST, VALIDATION_FAILED, "Request validation failed");
    body.setProperty(Problems.ERRORS, errors);
    return ResponseEntity.badRequest().body(body);
  }

  private static ResponseEntity<Object> asObject(ResponseEntity<ProblemDetail> response) {
    return ResponseEntity.status(response.getStatusCode())
        .headers(response.getHeaders())
        .body(response.getBody());
  }

  private FieldError toFieldError(ObjectError error) {
    String field =
        error instanceof org.springframework.validation.FieldError fe
            ? fe.getField()
            : error.getObjectName();
    return new FieldError(field, toCode(error.getCode()), error.getDefaultMessage());
  }

  /** Resolvable codes are most-specific first; the last one is the bare constraint name. */
  private static String constraintName(@Nullable String[] codes) {
    return codes == null || codes.length == 0 ? null : codes[codes.length - 1];
  }

  private static String lastNode(String path) {
    int dot = path.lastIndexOf('.');
    return dot < 0 ? path : path.substring(dot + 1);
  }

  /** {@code NotBlank -> NOT_BLANK}; stable, constraint-derived error codes. */
  static String toCode(@Nullable String constraint) {
    if (constraint == null || constraint.isBlank()) {
      return "INVALID";
    }
    return constraint.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase();
  }
}
