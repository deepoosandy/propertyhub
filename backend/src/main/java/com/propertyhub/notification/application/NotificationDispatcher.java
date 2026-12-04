package com.propertyhub.notification.application;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled outbox dispatcher ({@code app.notification.dispatcher.cron}). Safe with several
 * instances: each batch locks its rows with SKIP LOCKED. Runs at most {@link #MAX_BATCHES_PER_RUN}
 * batches so one run cannot starve the scheduler.
 */
@Component
public class NotificationDispatcher {

  static final int MAX_BATCHES_PER_RUN = 20;
  private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

  private final NotificationDeliveryService delivery;
  private final NotificationProperties props;
  private final Clock clock;

  public NotificationDispatcher(
      NotificationDeliveryService delivery, NotificationProperties props, Clock clock) {
    this.delivery = delivery;
    this.props = props;
    this.clock = clock;
  }

  /** Returns the number of rows processed. */
  @Scheduled(cron = "${app.notification.dispatcher.cron}")
  public int run() {
    int total = 0;
    for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
      int processed = delivery.deliverDue(clock.instant());
      total += processed;
      if (processed < props.dispatcher().batchSize()) {
        break;
      }
    }
    if (total > 0) {
      log.info("event=notifications_dispatched count={}", total);
    }
    return total;
  }
}
