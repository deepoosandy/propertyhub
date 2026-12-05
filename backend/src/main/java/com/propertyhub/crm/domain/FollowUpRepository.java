package com.propertyhub.crm.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FollowUpRepository extends JpaRepository<FollowUp, Long> {

  Optional<FollowUp> findByPublicIdAndOwnerUserId(String publicId, Long ownerUserId);

  /** A lead's follow-ups, latest due first, capped (ix_follow_ups_lead_due). */
  List<FollowUp> findByLeadIdOrderByDueAtDescIdDesc(Long leadId, Pageable limit);

  List<FollowUp> findByLeadIdAndStatus(Long leadId, FollowUpStatus status);

  /** Earliest open follow-up of a lead (lead.next_follow_up_at). */
  @Query(
      "select min(f.dueAt) from FollowUp f where f.leadId = :leadId"
          + " and f.status = com.propertyhub.crm.domain.FollowUpStatus.PENDING")
  Instant findNextDueAt(@Param("leadId") Long leadId);

  /** Owners with open follow-ups due in [from, to), with their count (daily summary). */
  @Query(
      "select f.ownerUserId, count(f) from FollowUp f"
          + " where f.status = com.propertyhub.crm.domain.FollowUpStatus.PENDING"
          + " and f.dueAt >= :from and f.dueAt < :to group by f.ownerUserId")
  List<Object[]> countOpenByOwner(@Param("from") Instant from, @Param("to") Instant to);

  /**
   * Claims the daily summary of an owner for a local date: 1 for the first caller, 0 afterwards
   * (primary key of crm_daily_summaries), so several instances send it once.
   */
  @Modifying
  @Query(
      value =
          "insert ignore into crm_daily_summaries (owner_user_id, summary_date, created_at)"
              + " values (:ownerUserId, :date, :now)",
      nativeQuery = true)
  int claimDailySummary(
      @Param("ownerUserId") long ownerUserId,
      @Param("date") LocalDate date,
      @Param("now") Instant now);

  /** Public ids of a lead's PENDING follow-ups. */
  @Query(
      "select f.publicId from FollowUp f where f.leadId = :leadId"
          + " and f.status = com.propertyhub.crm.domain.FollowUpStatus.PENDING")
  List<String> findOpenPublicIds(@Param("leadId") Long leadId);

  /** Cancels all PENDING follow-ups of a lead in one statement (archive). */
  @Modifying(flushAutomatically = true)
  @Query(
      "update FollowUp f set f.status = com.propertyhub.crm.domain.FollowUpStatus.CANCELLED,"
          + " f.completedAt = :now, f.updatedAt = :now, f.version = f.version + 1"
          + " where f.leadId = :leadId"
          + " and f.status = com.propertyhub.crm.domain.FollowUpStatus.PENDING")
  int cancelOpen(@Param("leadId") Long leadId, @Param("now") Instant now);
}
