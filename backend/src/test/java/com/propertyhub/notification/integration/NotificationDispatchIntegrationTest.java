package com.propertyhub.notification.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.application.NotificationDeliveryService;
import com.propertyhub.notification.application.NotificationDeliveryService.SmsClaim;
import com.propertyhub.notification.application.NotificationDispatcher;
import com.propertyhub.notification.application.SmsSender;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.support.AbstractIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Claim-then-send dispatcher against MySQL, with a recording SMS sender. */
@Testcontainers(disabledWithoutDocker = true)
class NotificationDispatchIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_877_700_000L);

  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private NotificationApi api;
  @Autowired private NotificationDispatcher dispatcher;
  @Autowired private NotificationDeliveryService delivery;
  @Autowired private NotificationRepository repository;
  @Autowired private RecordingSmsSender sender;

  @TestConfiguration(proxyBeanMethods = false)
  static class Config {
    @Bean
    @Primary
    RecordingSmsSender recordingSmsSender() {
      return new RecordingSmsSender();
    }
  }

  /** Remembers every send and whether a transaction was open at that moment. */
  static class RecordingSmsSender implements SmsSender {
    record Sent(String phone, String title, boolean inTransaction) {}

    final Queue<Sent> sent = new ConcurrentLinkedQueue<>();

    @Override
    public void send(String phone, String templateId, Map<String, String> variables) {
      sent.add(
          new Sent(
              phone,
              variables.get("propertyTitle"),
              TransactionSynchronizationManager.isActualTransactionActive()));
    }

    List<Sent> to(String phone) {
      return sent.stream().filter(s -> s.phone().equals(phone)).toList();
    }
  }

  private String phone() {
    return "+91" + PHONES.incrementAndGet();
  }

  private String sms(String phone, String title) {
    return tx.execute(s ->
        api.enqueue(
            NotificationRequest.sms(
                null, phone, "ENQUIRY_RECEIVED", Map.of("propertyTitle", title))));
  }

  private Map<String, Object> row(String publicId) {
    return jdbc.queryForMap(
        "select status, attempts from notifications where public_id = ?", publicId);
  }

  @Test
  void twoDispatchersSendEachRowOnceWithNoTransactionOpen() throws Exception {
    String phone = phone();
    List<String> ids = new ArrayList<>();
    for (int i = 0; i < 120; i++) {
      ids.add(sms(phone, "F" + i));
    }
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<Integer>> runs = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        runs.add(
            pool.submit(() -> {
              start.await();
              return dispatcher.run();
            }));
      }
      start.countDown();
      for (Future<Integer> run : runs) {
        run.get(60, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
    List<RecordingSmsSender.Sent> sends = sender.to(phone);
    assertThat(sends).hasSize(120);
    assertThat(sends.stream().map(RecordingSmsSender.Sent::title).distinct()).hasSize(120);
    assertThat(sends).noneMatch(RecordingSmsSender.Sent::inTransaction);
    assertThat(ids)
        .allSatisfy(id -> {
          assertThat(row(id).get("status")).isEqualTo("SENT");
          assertThat(((Number) row(id).get("attempts")).intValue()).isEqualTo(1);
        });
  }

  @Test
  void crashedSendIsRetriedAfterTheLeaseAndTheStaleOutcomeIsIgnored() {
    String phone = phone();
    String id = sms(phone, "Lease");
    // Dispatcher A claims and "crashes" before sending.
    SmsClaim claimA =
        delivery.claimDue(Instant.now()).sms().stream()
            .filter(c -> c.publicId().equals(id))
            .findFirst()
            .orElseThrow();
    // Within the lease nobody else picks it up.
    dispatcher.run();
    assertThat(sender.to(phone)).isEmpty();

    // Lease over → dispatcher B delivers it.
    jdbc.update(
        "update notifications set scheduled_at = utc_timestamp(6) - interval 1 second"
            + " where public_id = ?",
        id);
    dispatcher.run();
    assertThat(sender.to(phone)).hasSize(1);
    assertThat(row(id).get("status")).isEqualTo("SENT");
    assertThat(((Number) row(id).get("attempts")).intValue()).isEqualTo(2);

    // A late outcome from A does not overwrite B's.
    delivery.recordFailure(claimA, "MSG91_HTTP_500", false, Instant.now());
    assertThat(row(id).get("status")).isEqualTo("SENT");
  }

  @Test
  void lockedRowsAreSkippedNotWaitedFor() throws Exception {
    String phone = phone();
    String id = sms(phone, "Locked");
    Instant soon = Instant.now().plus(Duration.ofMinutes(1));
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<?> holder =
          pool.submit(() ->
              tx.executeWithoutResult(s -> {
                repository.lockDue(soon, 10_000);
                locked.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              }));
      assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();
      assertThat(delivery.claimDue(soon).sms()).noneMatch(c -> c.publicId().equals(id));
      assertThat(((Number) row(id).get("attempts")).intValue()).isZero();
      release.countDown();
      holder.get(30, TimeUnit.SECONDS);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    dispatcher.run();
    assertThat(sender.to(phone)).hasSize(1);
  }
}
