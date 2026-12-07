package com.propertyhub.crm.application;

import com.propertyhub.crm.domain.FollowUpRepository;
import com.propertyhub.crm.domain.SiteVisitRepository;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTemplates;
import com.propertyhub.subscription.api.EntitlementApi;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * REQ-004 r3: at 08:00 in {@code app.crm.time-zone} every entitled broker with open follow-ups or
 * scheduled visits today gets one in-app DAILY_SUMMARY, plus an SMS when the plan has
 * dailySummarySms (REQ-005). Once per broker per local day: the claim row in {@code
 * crm_daily_summaries} and the notification are written in one transaction, so a second run or
 * instance skips it and a failure leaves no claim.
 */
@Service
public class DailySummaryService {

  private static final Logger log = LoggerFactory.getLogger(DailySummaryService.class);

  private final FollowUpRepository followUps;
  private final SiteVisitRepository visits;
  private final NotificationApi notifications;
  private final EntitlementApi entitlements;
  private final IdentityApi identity;
  private final CrmProperties props;
  private final TransactionTemplate tx;
  private final Clock clock;

  public DailySummaryService(
      FollowUpRepository followUps,
      SiteVisitRepository visits,
      NotificationApi notifications,
      EntitlementApi entitlements,
      IdentityApi identity,
      CrmProperties props,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.followUps = followUps;
    this.visits = visits;
    this.notifications = notifications;
    this.entitlements = entitlements;
    this.identity = identity;
    this.props = props;
    this.tx = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  @Scheduled(cron = "${app.crm.daily-summary.cron}", zone = "${app.crm.time-zone}")
  public void scheduled() {
    run();
  }

  /** Sends today's summaries; returns how many were sent by this call. */
  public int run() {
    ZoneId zone = props.timeZone();
    Instant now = clock.instant();
    LocalDate today = now.atZone(zone).toLocalDate();
    Instant from = today.atStartOfDay(zone).toInstant();
    Instant to = today.plusDays(1).atStartOfDay(zone).toInstant();

    // owner -> {follow-ups, visits}
    Map<Long, long[]> counts = new TreeMap<>();
    tx.executeWithoutResult(s -> {
      for (Object[] row : followUps.countOpenByOwner(from, to)) {
        counts.computeIfAbsent((Long) row[0], k -> new long[2])[0] = ((Number) row[1]).longValue();
      }
      for (Object[] row : visits.countScheduledByOwner(from, to)) {
        counts.computeIfAbsent((Long) row[0], k -> new long[2])[1] = ((Number) row[1]).longValue();
      }
    });

    int sent = 0;
    for (Map.Entry<Long, long[]> e : counts.entrySet()) {
      long ownerId = e.getKey();
      if (!entitlements.hasCrmAccess(ownerId)) {
        continue;
      }
      Boolean done =
          tx.execute(s -> {
            if (followUps.claimDailySummary(ownerId, today, now) == 0) {
              return false;
            }
            Map<String, String> payload =
                Map.of(
                    "followUps", Long.toString(e.getValue()[0]),
                    "siteVisits", Long.toString(e.getValue()[1]));
            notifications.enqueue(
                NotificationRequest.inApp(
                    ownerId, NotificationTemplates.DAILY_SUMMARY, payload, null));
            if (entitlements.effectivePlan(ownerId).dailySummarySms()) {
              identity
                  .findContact(ownerId)
                  .map(UserContact::phone)
                  .ifPresent(phone ->
                      notifications.enqueue(
                          NotificationRequest.sms(
                              ownerId, phone, NotificationTemplates.DAILY_SUMMARY, payload)));
            }
            return true;
          });
      if (Boolean.TRUE.equals(done)) {
        sent++;
      }
    }
    log.info("event=crm_daily_summary date={} candidates={} sent={}", today, counts.size(), sent);
    return sent;
  }
}
