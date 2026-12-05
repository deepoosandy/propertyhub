package com.propertyhub.crm.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SiteVisitRepository extends JpaRepository<SiteVisit, Long> {

  Optional<SiteVisit> findByPublicIdAndOwnerUserId(String publicId, Long ownerUserId);

  /** A lead's visits, latest first, capped (ix_site_visits_lead_scheduled). */
  List<SiteVisit> findByLeadIdOrderByScheduledAtDescIdDesc(Long leadId, Pageable limit);

  List<SiteVisit> findByLeadIdAndStatus(Long leadId, SiteVisitStatus status);

  /** Calendar (ix_site_visits_owner_scheduled), earliest first. */
  List<SiteVisit>
      findByOwnerUserIdAndScheduledAtGreaterThanEqualAndScheduledAtLessThanOrderByScheduledAtAscIdAsc(
          Long ownerUserId, Instant from, Instant to);

  /** Dashboard: not-cancelled visits today and this week, in one statement. */
  @Query(
      "select new com.propertyhub.crm.domain.VisitCounts("
          + " coalesce(sum(case when v.scheduledAt >= :dayStart and v.scheduledAt < :dayEnd"
          + " then 1 else 0 end), 0), count(v))"
          + " from SiteVisit v where v.ownerUserId = :ownerUserId"
          + " and v.status <> com.propertyhub.crm.domain.SiteVisitStatus.CANCELLED"
          + " and v.scheduledAt >= :weekStart and v.scheduledAt < :weekEnd")
  VisitCounts countForDashboard(
      @Param("ownerUserId") Long ownerUserId,
      @Param("dayStart") Instant dayStart,
      @Param("dayEnd") Instant dayEnd,
      @Param("weekStart") Instant weekStart,
      @Param("weekEnd") Instant weekEnd);

  /** Owners with SCHEDULED visits in [from, to), with their count (daily summary). */
  @Query(
      "select v.ownerUserId, count(v) from SiteVisit v"
          + " where v.status = com.propertyhub.crm.domain.SiteVisitStatus.SCHEDULED"
          + " and v.scheduledAt >= :from and v.scheduledAt < :to group by v.ownerUserId")
  List<Object[]> countScheduledByOwner(@Param("from") Instant from, @Param("to") Instant to);

  /** Cancels all SCHEDULED visits of a lead in one statement (archive). */
  @Modifying(flushAutomatically = true)
  @Query(
      "update SiteVisit v set v.status = com.propertyhub.crm.domain.SiteVisitStatus.CANCELLED,"
          + " v.updatedAt = :now, v.version = v.version + 1 where v.leadId = :leadId"
          + " and v.status = com.propertyhub.crm.domain.SiteVisitStatus.SCHEDULED")
  int cancelScheduled(@Param("leadId") Long leadId, @Param("now") Instant now);
}
