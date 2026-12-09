package com.propertyhub.subscription.application;

import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;

/**
 * Reruns a whole transaction that lost a row-lock race (MySQL deadlock victim 1213 or lock wait
 * timeout 1205). The failed attempt was rolled back in full, so running it again is safe. Used
 * around payment settlement, which may meet the lifecycle job or a concurrent webhook.
 */
final class LockRetry {

  private static final Logger log = LoggerFactory.getLogger(LockRetry.class);

  /** One try plus two retries. */
  static final int ATTEMPTS = 3;

  static final Duration BACKOFF = Duration.ofMillis(50);

  private static final int MYSQL_DEADLOCK = 1213;
  private static final int MYSQL_LOCK_WAIT_TIMEOUT = 1205;

  private LockRetry() {}

  static <T> T run(String operation, Supplier<T> work) {
    return run(operation, ATTEMPTS, BACKOFF, work);
  }

  static <T> T run(String operation, int attempts, Duration backoff, Supplier<T> work) {
    for (int attempt = 1; ; attempt++) {
      try {
        return work.get();
      } catch (RuntimeException e) {
        if (attempt >= attempts || !isLockFailure(e)) {
          throw e;
        }
        log.warn("event=lock_retry operation={} attempt={}", operation, attempt);
        pause(backoff.multipliedBy(attempt));
      }
    }
  }

  static boolean isLockFailure(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof PessimisticLockingFailureException
          || t instanceof PessimisticLockException
          || t instanceof LockTimeoutException) {
        return true;
      }
      if (t instanceof SQLException sql
          && (sql.getErrorCode() == MYSQL_DEADLOCK
              || sql.getErrorCode() == MYSQL_LOCK_WAIT_TIMEOUT
              || "40001".equals(sql.getSQLState()))) {
        return true;
      }
      if (t.getCause() == t) {
        break;
      }
    }
    return false;
  }

  private static void pause(Duration d) {
    if (d.isZero()) {
      return;
    }
    try {
      Thread.sleep(d);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while retrying", e);
    }
  }
}
