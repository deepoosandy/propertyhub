package com.propertyhub.notification.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.application.NotificationDeliveryService;
import com.propertyhub.notification.application.NotificationDispatcher;
import com.propertyhub.notification.application.NotificationService;
import com.propertyhub.notification.domain.NotificationRepository;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** REQ-004 outbox and in-app inbox against MySQL. */
@Testcontainers(disabledWithoutDocker = true)
class NotificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_866_600_000L);
  private static final String BASE = "/api/v1/me/notifications";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private NotificationApi api;
  @Autowired private NotificationService service;
  @Autowired private NotificationDispatcher dispatcher;
  @Autowired private NotificationDeliveryService delivery;
  @Autowired private NotificationRepository repository;
  @Autowired private EntityManagerFactory emf;

  private record Caller(long id, String publicId, String bearer, String phone) {}

  private Caller user() {
    String publicId = Ulid.generate();
    String phone = "+91" + PHONES.incrementAndGet();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Test User', now(6), now(6))",
        publicId,
        phone);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(
        id, publicId, "Bearer " + tokens.issue(publicId, List.of("USER")).value(), phone);
  }

  private String inApp(Caller c, String lead) {
    return tx.execute(s ->
        api.enqueue(
            NotificationRequest.inApp(
                c.id(), "FOLLOW_UP_DUE", Map.of("leadName", lead, "note", "call"), null)));
  }

  private JsonNode getJson(String url, Caller c) throws Exception {
    return json.readTree(
        mvc.perform(get(url).header("Authorization", c.bearer()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  private long unread(Caller c) throws Exception {
    return getJson(BASE + "/unread-count", c).get("count").asLong();
  }

  @Test
  void enqueueRollsBackWithTheCallersTransaction() {
    Caller c = user();
    tx.executeWithoutResult(s -> {
      api.enqueue(NotificationRequest.inApp(c.id(), "FOLLOW_UP_DUE", Map.of(), null));
      api.enqueue(NotificationRequest.sms(c.id(), c.phone(), "ENQUIRY_RECEIVED", Map.of()));
      s.setRollbackOnly();
    });
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notifications where user_id = ?", Long.class, c.id()))
        .isZero();

    inApp(c, "Ravi");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notifications where user_id = ?", Long.class, c.id()))
        .isEqualTo(1);
  }

  @Test
  void concurrentDispatchersSendEachDueRowOnce() throws Exception {
    Caller c = user();
    List<String> ids = new ArrayList<>();
    tx.executeWithoutResult(s -> {
      for (int i = 0; i < 120; i++) {
        ids.add(
            api.enqueue(
                NotificationRequest.sms(
                    c.id(), c.phone(), "ENQUIRY_RECEIVED", Map.of("propertyTitle", "F" + i))));
      }
    });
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
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "select status, attempts from notifications where user_id = ? and channel = 'SMS'",
            c.id());
    assertThat(rows).hasSize(120);
    assertThat(rows)
        .allSatisfy(r -> {
          assertThat(r.get("status")).isEqualTo("SENT");
          assertThat(((Number) r.get("attempts")).intValue()).isEqualTo(1);
        });
  }

  @Test
  void lockedRowsAreSkippedNotWaitedFor() throws Exception {
    Caller c = user();
    String id =
        tx.execute(
            s -> api.enqueue(NotificationRequest.sms(c.id(), c.phone(), "ENQUIRY_RECEIVED", null)));
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<?> holder =
          pool.submit(() ->
              tx.executeWithoutResult(s -> {
                repository.lockDue(Instant.now().plus(Duration.ofMinutes(1)), 10_000);
                locked.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              }));
      assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();
      delivery.deliverDue(Instant.now().plus(Duration.ofMinutes(1)));
      assertThat(attempts(id)).isZero();
      release.countDown();
      holder.get(30, TimeUnit.SECONDS);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    dispatcher.run();
    assertThat(attempts(id)).isEqualTo(1);
  }

  private int attempts(String publicId) {
    return jdbc.queryForObject(
        "select attempts from notifications where public_id = ?", Integer.class, publicId);
  }

  @Test
  void inboxIsPerUserAndSupportsReadFlows() throws Exception {
    Caller a = user();
    Caller b = user();
    String first = inApp(a, "First");
    inApp(a, "Second");
    String third = inApp(a, "Third");
    String bItem = inApp(b, "Other");
    // Not in the inbox: a future in-app item and an SMS.
    tx.executeWithoutResult(s -> {
      api.enqueue(
          NotificationRequest.inApp(
              a.id(), "FOLLOW_UP_DUE", Map.of(), Instant.now().plus(Duration.ofDays(1))));
      api.enqueue(NotificationRequest.sms(a.id(), a.phone(), "ENQUIRY_RECEIVED", Map.of()));
    });

    JsonNode page = getJson(BASE + "?size=2", a);
    assertThat(page.get("totalItems").asLong()).isEqualTo(3);
    assertThat(page.get("totalPages").asInt()).isEqualTo(2);
    assertThat(page.get("items").get(0).get("id").asText()).isEqualTo(third);
    assertThat(page.get("items").get(0).get("title").asText()).isEqualTo("Follow-up due");
    assertThat(page.get("items").get(0).get("body").asText())
        .isEqualTo("Follow up with Third: call");
    assertThat(page.get("items").get(0).get("read").asBoolean()).isFalse();
    assertThat(unread(a)).isEqualTo(3);

    // Another user's item is invisible.
    mvc.perform(post(BASE + "/" + bItem + "/read").header("Authorization", a.bearer()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
    mvc.perform(post(BASE + "/" + first + "/read").header("Authorization", a.bearer()))
        .andExpect(status().isNoContent());
    mvc.perform(post(BASE + "/" + first + "/read").header("Authorization", a.bearer()))
        .andExpect(status().isNoContent());
    assertThat(unread(a)).isEqualTo(2);
    JsonNode unreadOnly = getJson(BASE + "?unreadOnly=true", a);
    assertThat(unreadOnly.get("totalItems").asLong()).isEqualTo(2);
    JsonNode all = getJson(BASE, a);
    assertThat(all.get("items").get(2).get("read").asBoolean()).isTrue();
    assertThat(all.get("items").get(2).hasNonNull("readAt")).isTrue();

    mvc.perform(post(BASE + "/read-all").header("Authorization", a.bearer()))
        .andExpect(status().isNoContent());
    assertThat(unread(a)).isZero();
    assertThat(unread(b)).isEqualTo(1);
    assertThat(getJson(BASE, b).get("items").get(0).get("id").asText()).isEqualTo(bItem);

    // The future in-app item stays hidden until it is due.
    assertThat(getJson(BASE, a).get("totalItems").asLong()).isEqualTo(3);
  }

  @Test
  void statementCountIsConstantPerPage() {
    Caller few = user();
    Caller many = user();
    for (int i = 0; i < 2; i++) {
      inApp(few, "L" + i);
    }
    for (int i = 0; i < 8; i++) {
      inApp(many, "L" + i);
    }
    Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      assertThat(service.inbox(caller(few), false, 0, 20).items()).hasSize(2);
      long forTwo = stats.getPrepareStatementCount();
      stats.clear();
      assertThat(service.inbox(caller(many), false, 0, 20).items()).hasSize(8);
      long forEight = stats.getPrepareStatementCount();
      assertThat(forEight).isEqualTo(forTwo);
    } finally {
      stats.setStatisticsEnabled(false);
    }
  }

  private static CurrentUser caller(Caller c) {
    return new CurrentUser(c.publicId(), Set.of("USER"));
  }
}
