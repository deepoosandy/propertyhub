package com.propertyhub.crm.application;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;

/** {@link CrmProperties} as application.yml sets them, for unit tests. */
final class CrmTestProperties {

  static final List<String> LOST_REASONS =
      List.of(
          "BUDGET_MISMATCH",
          "BOUGHT_ELSEWHERE",
          "NOT_INTERESTED",
          "NOT_REACHABLE",
          "LOCATION_MISMATCH",
          "OTHER");

  private CrmTestProperties() {}

  static CrmProperties of(Duration enquiryRepeatWindow, CrmProperties.RateLimits rateLimit) {
    return new CrmProperties(
        enquiryRepeatWindow,
        rateLimit,
        ZoneId.of("Asia/Kolkata"),
        LOST_REASONS,
        Duration.ofDays(7),
        Duration.ofDays(62));
  }
}
