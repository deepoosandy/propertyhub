package com.propertyhub.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

class GlobalExceptionHandlerLockTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  @Test
  void lockFailuresAreRetryable409ConcurrentUpdate() {
    for (Exception ex :
        new Exception[] {
          new CannotAcquireLockException("Lock wait timeout exceeded"),
          new PessimisticLockingFailureException("Deadlock found"),
          new jakarta.persistence.PessimisticLockException("locked"),
          new jakarta.persistence.LockTimeoutException("timeout")
        }) {
      ResponseEntity<ProblemDetail> response = handler.handlePessimisticLock(ex);
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      ProblemDetail body = response.getBody();
      assertThat(body).isNotNull();
      assertThat(body.getProperties())
          .containsEntry("code", GlobalExceptionHandler.CONCURRENT_UPDATE)
          .containsEntry("retryable", true);
      assertThat(body.getDetail()).doesNotContain("Lock wait").doesNotContain("Deadlock");
    }
  }
}
