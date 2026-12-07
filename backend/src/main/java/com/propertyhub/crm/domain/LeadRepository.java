package com.propertyhub.crm.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeadRepository extends JpaRepository<Lead, Long> {

  /**
   * The owner's live lead for this phone, row-locked ({@code SELECT ... FOR UPDATE} through
   * uk_leads_owner_active_phone) so enquiries joining one lead are serialised.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from Lead l where l.ownerUserId = :ownerUserId and l.activePhone = :phone")
  Optional<Lead> findLiveForUpdate(Long ownerUserId, String phone);

  /** The owner's live lead for this phone (plain read; duplicate check). */
  @Query("select l from Lead l where l.ownerUserId = :ownerUserId and l.activePhone = :phone")
  Optional<Lead> findLive(Long ownerUserId, String phone);

  /**
   * As {@link #findByPublicIdAndOwnerUserId}, row-locked. Every CRM write locks the lead first, so
   * writes on one lead are serialised (child rows reference the lead; without this, two writers
   * holding the FK share lock would deadlock when both update the lead).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from Lead l where l.publicId = :publicId and l.ownerUserId = :ownerUserId")
  Optional<Lead> findOwnedForUpdate(
      @Param("publicId") String publicId, @Param("ownerUserId") Long ownerUserId);

  /** Row-locked by internal id (see {@link #findOwnedForUpdate}). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from Lead l where l.id = :id")
  Optional<Lead> findByIdForUpdate(@Param("id") Long id);

  /** One of the owner's leads, archived ones included (other owners' leads are "not found"). */
  Optional<Lead> findByPublicIdAndOwnerUserId(String publicId, Long ownerUserId);

  /** Public ids by internal id (enquiry inbox, visit lists). */
  @Query("select l.id, l.publicId, l.contactName, l.contactPhone from Lead l where l.id in :ids")
  List<Object[]> findRefs(@Param("ids") Collection<Long> ids);

  /**
   * Dashboard counts in one statement (ix_leads_owner_follow_up): overdue = next follow-up before
   * now; due today = from now to the end of the local day; new = created since {@code newSince}.
   */
  @Query(
      "select new com.propertyhub.crm.domain.LeadCounts("
          + " coalesce(sum(case when l.nextFollowUpAt < :now then 1 else 0 end), 0),"
          + " coalesce(sum(case when l.nextFollowUpAt >= :now and l.nextFollowUpAt < :dayEnd"
          + " then 1 else 0 end), 0),"
          + " coalesce(sum(case when l.createdAt >= :newSince then 1 else 0 end), 0))"
          + " from Lead l where l.ownerUserId = :ownerUserId and l.deletedAt is null")
  LeadCounts countForDashboard(
      @Param("ownerUserId") Long ownerUserId,
      @Param("now") Instant now,
      @Param("dayEnd") Instant dayEnd,
      @Param("newSince") Instant newSince);

  /** Open leads of an owner (REQ-005 lead limit): not WON/LOST and not archived. */
  @Query(
      "select count(l) from Lead l where l.ownerUserId = :ownerUserId and l.deletedAt is null"
          + " and l.stage not in (com.propertyhub.crm.domain.LeadStage.WON,"
          + " com.propertyhub.crm.domain.LeadStage.LOST)")
  long countOpen(@Param("ownerUserId") Long ownerUserId);

  /** Live leads per stage. */
  @Query(
      "select l.stage, count(l) from Lead l where l.ownerUserId = :ownerUserId"
          + " and l.deletedAt is null group by l.stage")
  List<Object[]> countByStage(@Param("ownerUserId") Long ownerUserId);

  /**
   * Activity time without a version bump (system bookkeeping must not make the broker's next PATCH
   * stale). Flushes pending entity changes first; call it after the lead's own changes.
   */
  @Modifying(flushAutomatically = true)
  @Query("update Lead l set l.lastActivityAt = :now where l.id = :id")
  int touch(@Param("id") Long id, @Param("now") Instant now);

  /** next_follow_up_at = earliest PENDING follow-up (no version bump, see {@link #touch}). */
  @Modifying(flushAutomatically = true)
  @Query(
      value =
          "update leads l set l.next_follow_up_at = (select min(f.due_at) from follow_ups f"
              + " where f.lead_id = l.id and f.status = 'PENDING') where l.id = :id",
      nativeQuery = true)
  int syncNextFollowUp(@Param("id") Long id);
}
