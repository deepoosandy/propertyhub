package com.propertyhub.listing.application;

import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves ACTIVE listings past {@code expires_at} to EXPIRED (REQ-002 rule 5), one transaction per
 * batch. No distributed lock (single instance; ShedLock not available): every batch re-checks its
 * condition, so overlapping or repeated runs are harmless.
 */
@Component
public class ListingExpiryJob {

  private static final Logger log = LoggerFactory.getLogger(ListingExpiryJob.class);

  private final ListingModerationService listings;
  private final ListingExpiryProperties settings;
  private final Clock clock;

  public ListingExpiryJob(
      ListingModerationService listings, ListingExpiryProperties settings, Clock clock) {
    this.listings = listings;
    this.settings = settings;
    this.clock = clock;
  }

  /** Returns the number of listings expired. */
  @Scheduled(cron = "${app.listing.expiry-job.cron}")
  public int run() {
    Instant now = clock.instant();
    int total = 0;
    int changed;
    do {
      changed = listings.expireBatch(now, settings.batchSize());
      total += changed;
    } while (changed > 0);
    if (total > 0) {
      log.info("event=listings_expired count={}", total);
    }
    return total;
  }
}
