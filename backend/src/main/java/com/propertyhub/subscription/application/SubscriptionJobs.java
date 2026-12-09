package com.propertyhub.subscription.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTemplates;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PaymentRepository;
import com.propertyhub.subscription.domain.PaymentStatus;
import com.propertyhub.subscription.domain.PlanKind;
import com.propertyhub.subscription.domain.Subscription;
import com.propertyhub.subscription.domain.SubscriptionRepository;
import com.propertyhub.subscription.domain.SubscriptionStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Purchase upkeep (REQ-005 r7). Lifecycle: ACTIVE purchases past their end → EXPIRED, SCHEDULED
 * ones whose start has come → ACTIVE (conditional bulk updates: reruns and parallel instances are
 * harmless; entitlements compare the period anyway). Renewal reminder: once per paid PLAN, {@code
 * app.payment.renewal-reminder-before} before it ends with nothing lined up after it, in-app + SMS;
 * the claim on {@code reminder_sent_at} and the notifications commit together.
 */
@Service
public class SubscriptionJobs {

  private static final Logger log = LoggerFactory.getLogger(SubscriptionJobs.class);
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

  private final SubscriptionRepository subscriptions;
  private final PaymentRepository payments;
  private final SubscriptionProperties subscriptionProps;
  private final NotificationApi notifications;
  private final IdentityApi identity;
  private final PaymentProperties props;
  private final UserLock userLock;
  private final TransactionTemplate tx;
  private final Clock clock;

  public SubscriptionJobs(
      SubscriptionRepository subscriptions,
      PaymentRepository payments,
      SubscriptionProperties subscriptionProps,
      NotificationApi notifications,
      IdentityApi identity,
      PaymentProperties props,
      UserLock userLock,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.userLock = userLock;
    this.subscriptions = subscriptions;
    this.payments = payments;
    this.subscriptionProps = subscriptionProps;
    this.notifications = notifications;
    this.identity = identity;
    this.props = props;
    this.tx = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  @Scheduled(cron = "${app.payment.lifecycle-job.cron}")
  public void scheduledLifecycle() {
    runLifecycle();
  }

  @Scheduled(cron = "${app.payment.renewal-reminder-job.cron}")
  public void scheduledReminders() {
    runRenewalReminders();
  }

  /** Returns {expired, started}; also cancels unpaid checkouts older than the checkout TTL. */
  public int[] runLifecycle() {
    Instant now = clock.instant();
    cancelStaleCheckouts(now);
    int[] counts =
        tx.execute(s ->
            new int[] {
              subscriptions.expireEnded(SubscriptionStatus.ACTIVE, SubscriptionStatus.EXPIRED, now),
              subscriptions.startDue(SubscriptionStatus.SCHEDULED, SubscriptionStatus.ACTIVE, now)
            });
    // A SCHEDULED purchase whose whole period passed while the job was off.
    tx.executeWithoutResult(s ->
        subscriptions.expireEnded(SubscriptionStatus.SCHEDULED, SubscriptionStatus.EXPIRED, now));
    if (counts[0] + counts[1] > 0) {
      log.info("event=subscription_lifecycle expired={} started={}", counts[0], counts[1]);
    }
    return counts;
  }

  /**
   * REQ-005 r8 decision B: unpaid checkouts older than {@code app.subscription.checkout-ttl} are
   * cancelled with their CREATED payments; a payment that still arrives later is settled by the
   * credit rule at activation. One transaction per user that takes the user lock first, like
   * checkout and settlement, so it waits for them instead of deadlocking with them (it then touches
   * only that user's purchase and payment rows, as checkout's upgrade replacement does). Returns
   * the number of purchases cancelled.
   */
  public int cancelStaleCheckouts(Instant now) {
    Instant cutoff = now.minus(subscriptionProps.checkoutTtl());
    List<Long> users =
        tx.execute(s ->
            subscriptions.findUsersWithStalePending(
                SubscriptionStatus.PENDING_PAYMENT,
                cutoff,
                PageRequest.of(0, props.jobBatchSize())));
    int cancelled = 0;
    for (Long userId : users == null ? List.<Long>of() : users) {
      Integer n =
          LockRetry.run("checkout_expiry", () -> tx.execute(s -> cancelStaleOf(userId, cutoff)));
      cancelled += n == null ? 0 : n;
    }
    if (cancelled > 0) {
      log.info("event=checkouts_expired count={}", cancelled);
    }
    return cancelled;
  }

  private int cancelStaleOf(long userId, Instant cutoff) {
    userLock.lock(userId);
    List<Long> stale = new ArrayList<>();
    for (Subscription s : subscriptions.lockAllOfUser(userId)) {
      if (s.getStatus() == SubscriptionStatus.PENDING_PAYMENT
          && s.getCreatedAt().isBefore(cutoff)) {
        s.cancelPending();
        stale.add(s.getId());
      }
    }
    if (!stale.isEmpty()) {
      payments.failCreated(
          stale, PaymentStatus.CREATED, PaymentStatus.FAILED, Payment.CHECKOUT_EXPIRED);
    }
    return stale.size();
  }

  /** Sends due renewal reminders; returns how many this call sent. */
  public int runRenewalReminders() {
    Instant now = clock.instant();
    List<Long> due =
        tx.execute(s ->
            subscriptions.findReminderDue(
                PlanKind.PLAN,
                SubscriptionStatus.ACTIVE,
                EntitlementService.RUNNING,
                now,
                now.plus(props.renewalReminderBefore()),
                PageRequest.of(0, props.jobBatchSize())));
    int sent = 0;
    for (Long id : due) {
      Boolean done =
          tx.execute(s -> {
            if (subscriptions.claimReminder(id, now) == 0) {
              return false;
            }
            Subscription sub = subscriptions.findById(id).orElseThrow();
            Map<String, String> payload =
                Map.of(
                    "planName", sub.snapshot().name(),
                    "endsOn", DATE.format(sub.getEndsAt().atZone(props.zone())));
            long userId = sub.getUserId();
            notifications.enqueue(
                NotificationRequest.inApp(
                    userId, NotificationTemplates.PLAN_RENEWAL_DUE, payload, null));
            identity
                .findContact(userId)
                .map(UserContact::phone)
                .ifPresent(phone ->
                    notifications.enqueue(
                        NotificationRequest.sms(
                            userId, phone, NotificationTemplates.PLAN_RENEWAL_DUE, payload)));
            return true;
          });
      if (Boolean.TRUE.equals(done)) {
        sent++;
      }
    }
    if (!due.isEmpty()) {
      log.info("event=plan_renewal_reminders candidates={} sent={}", due.size(), sent);
    }
    return sent;
  }
}
