package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.PessimisticLockException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.JpaSystemException;

class LockRetryTest {

  @Test
  void rerunsAfterALostDeadlockAndReturnsTheResult() {
    AtomicInteger calls = new AtomicInteger();
    String result =
        LockRetry.run(
            "t",
            3,
            Duration.ZERO,
            () -> {
              if (calls.incrementAndGet() < 3) {
                throw new CannotAcquireLockException("Deadlock found");
              }
              return "ok";
            });
    assertThat(result).isEqualTo("ok");
    assertThat(calls).hasValue(3);
  }

  @Test
  void givesUpAfterTheLastAttempt() {
    AtomicInteger calls = new AtomicInteger();
    assertThatThrownBy(() ->
            LockRetry.run(
                "t",
                3,
                Duration.ZERO,
                () -> {
                  calls.incrementAndGet();
                  throw new CannotAcquireLockException("Lock wait timeout");
                }))
        .isInstanceOf(CannotAcquireLockException.class);
    assertThat(calls).hasValue(3);
  }

  @Test
  void otherFailuresAreNotRetried() {
    AtomicInteger calls = new AtomicInteger();
    assertThatThrownBy(() ->
            LockRetry.run(
                "t",
                3,
                Duration.ZERO,
                () -> {
                  calls.incrementAndGet();
                  throw new DataIntegrityViolationException("duplicate");
                }))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(calls).hasValue(1);
  }

  @Test
  void recognisesWrappedMySqlLockErrors() {
    assertThat(
            LockRetry.isLockFailure(
                new JpaSystemException(
                    new RuntimeException(
                        new SQLException(
                            "Deadlock found when trying to get lock", "40001", 1213)))))
        .isTrue();
    assertThat(
            LockRetry.isLockFailure(
                new RuntimeException(
                    new SQLException("Lock wait timeout exceeded", "HY000", 1205))))
        .isTrue();
    assertThat(LockRetry.isLockFailure(new PessimisticLockException("x"))).isTrue();
    assertThat(LockRetry.isLockFailure(new SQLException("Duplicate entry", "23000", 1062)))
        .isFalse();
  }
}
