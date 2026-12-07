package com.propertyhub.subscription.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A plan as bought ({@code subscriptions.plan_snapshot}): price and limits frozen at purchase, so
 * later admin edits do not change a running purchase. {@code totalPaise} is the price of this
 * purchase before any upgrade credit and {@code periodDays} its length (the base of later credit).
 */
public record PlanSnapshot(
    String code,
    String audience,
    String kind,
    String name,
    long pricePaise,
    int durationDays,
    int quarterlyDiscountPct,
    int yearlyDiscountPct,
    Integer maxActiveListings,
    Integer maxOperatingCities,
    Integer maxOpenLeads,
    boolean crmEnabled,
    boolean smsReminders,
    boolean dailySummarySms,
    int featuredPerMonth,
    boolean priorityReview,
    long totalPaise,
    int periodDays) {

  public static PlanSnapshot of(Plan p, long totalPaise, int periodDays) {
    return new PlanSnapshot(
        p.getCode(),
        p.getAudience() == null ? null : p.getAudience().name(),
        p.getKind() == null ? null : p.getKind().name(),
        p.getName(),
        p.getPricePaise(),
        p.getDurationDays(),
        p.getQuarterlyDiscountPct(),
        p.getYearlyDiscountPct(),
        p.getMaxActiveListings(),
        p.getMaxOperatingCities(),
        p.getMaxOpenLeads(),
        p.isCrmEnabled(),
        p.isSmsReminders(),
        p.isDailySummarySms(),
        p.getFeaturedPerMonth(),
        p.isPriorityReview(),
        totalPaise,
        periodDays);
  }

  Map<String, Object> toMap() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("code", code);
    m.put("audience", audience);
    m.put("kind", kind);
    m.put("name", name);
    m.put("pricePaise", pricePaise);
    m.put("durationDays", durationDays);
    m.put("quarterlyDiscountPct", quarterlyDiscountPct);
    m.put("yearlyDiscountPct", yearlyDiscountPct);
    m.put("maxActiveListings", maxActiveListings);
    m.put("maxOperatingCities", maxOperatingCities);
    m.put("maxOpenLeads", maxOpenLeads);
    m.put("crmEnabled", crmEnabled);
    m.put("smsReminders", smsReminders);
    m.put("dailySummarySms", dailySummarySms);
    m.put("featuredPerMonth", featuredPerMonth);
    m.put("priorityReview", priorityReview);
    m.put("totalPaise", totalPaise);
    m.put("periodDays", periodDays);
    return m;
  }

  static PlanSnapshot fromMap(Map<String, Object> m) {
    return new PlanSnapshot(
        (String) m.get("code"),
        (String) m.get("audience"),
        (String) m.get("kind"),
        (String) m.get("name"),
        num(m, "pricePaise").longValue(),
        num(m, "durationDays").intValue(),
        num(m, "quarterlyDiscountPct").intValue(),
        num(m, "yearlyDiscountPct").intValue(),
        optInt(m, "maxActiveListings"),
        optInt(m, "maxOperatingCities"),
        optInt(m, "maxOpenLeads"),
        Boolean.TRUE.equals(m.get("crmEnabled")),
        Boolean.TRUE.equals(m.get("smsReminders")),
        Boolean.TRUE.equals(m.get("dailySummarySms")),
        num(m, "featuredPerMonth").intValue(),
        Boolean.TRUE.equals(m.get("priorityReview")),
        num(m, "totalPaise").longValue(),
        num(m, "periodDays").intValue());
  }

  private static Number num(Map<String, Object> m, String key) {
    Object v = m.get(key);
    return v instanceof Number n ? n : 0;
  }

  private static Integer optInt(Map<String, Object> m, String key) {
    return m.get(key) instanceof Number n ? n.intValue() : null;
  }
}
