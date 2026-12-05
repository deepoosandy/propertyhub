package com.propertyhub.notification.application;

import com.propertyhub.notification.application.NotificationDeliveryService.Batch;
import com.propertyhub.notification.application.NotificationDeliveryService.SmsClaim;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled outbox dispatcher ({@code app.notification.dispatcher.cron}), claim-then-send: rows are
 * claimed in a short transaction, SMS are sent with no transaction or DB connection held, and each
 * outcome is recorded in its own short transaction. Safe with several instances (SKIP LOCKED +
 * lease). Stops the run when the provider is unreachable, and never starts a send that could still
 * be running when the claim's lease ends (now + connect + read timeout; another dispatcher may own
 * the row by then): unsent claims are released without counting the attempt. At most {@link
 * #MAX_BATCHES_PER_RUN} batches.
 */
@Component
public class NotificationDispatcher {

  static final int MAX_BATCHES_PER_RUN = 20;
  private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

  private final NotificationDeliveryService delivery;
  private final SmsSender sms;
  private final NotificationProperties props;
  private final Duration sendBudget;
  private final Clock clock;

  public NotificationDispatcher(
      NotificationDeliveryService delivery,
      SmsSender sms,
      NotificationProperties props,
      Msg91SmsProperties msg91,
      Clock clock) {
    this.delivery = delivery;
    this.sms = sms;
    this.props = props;
    this.sendBudget = orZero(msg91.connectTimeout()).plus(orZero(msg91.readTimeout()));
    this.clock = clock;
  }

  private static Duration orZero(Duration d) {
    return d == null ? Duration.ZERO : d;
  }

  /** Returns the number of rows claimed. */
  @Scheduled(cron = "${app.notification.dispatcher.cron}")
  public int run() {
    int total = 0;
    for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
      Batch batch = delivery.claimDue(clock.instant());
      total += batch.size();
      boolean keepGoing = send(batch.sms());
      if (!keepGoing || batch.size() < props.dispatcher().batchSize()) {
        break;
      }
    }
    if (total > 0) {
      log.info("event=notifications_dispatched count={}", total);
    }
    return total;
  }

  /** Returns false when the run should stop (provider unreachable or lease running out). */
  private boolean send(List<SmsClaim> claims) {
    for (int i = 0; i < claims.size(); i++) {
      SmsClaim claim = claims.get(i);
      if (!clock.instant().plus(sendBudget).isBefore(claim.leaseUntil())) {
        // A send now could outlive the lease, after which the row may be another dispatcher's.
        // Give the rest back (version-guarded, so a row already re-claimed is left alone).
        claims.subList(i, claims.size()).forEach(c -> delivery.release(c, clock.instant()));
        log.warn("event=notification_lease_running_out released={}", claims.size() - i);
        return false;
      }
      try {
        sms.send(claim.phone(), claim.templateId(), claim.payload());
        delivery.recordSent(claim, clock.instant());
      } catch (SmsDeliveryException e) {
        delivery.recordFailure(claim, e.getMessage(), e.isPermanent(), clock.instant());
        if (SmsDeliveryException.UNREACHABLE.equals(e.getMessage())) {
          claims.subList(i + 1, claims.size()).forEach(c -> delivery.release(c, clock.instant()));
          log.warn("event=notification_provider_unreachable released={}", claims.size() - i - 1);
          return false;
        }
      } catch (RuntimeException e) {
        // Exception messages may echo request data: store the type only.
        delivery.recordFailure(
            claim, "UNEXPECTED_ERROR " + e.getClass().getSimpleName(), false, clock.instant());
      }
    }
    return true;
  }
}
