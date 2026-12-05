package com.propertyhub.listing.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Shortlists; soft-deleted listings are never counted or listed. */
public interface ShortlistRepository extends JpaRepository<ShortlistEntry, ShortlistEntry.Key> {

  /** Adds the entry; a no-op when it already exists (idempotent PUT, safe under concurrency). */
  @Modifying(flushAutomatically = true)
  @Query(
      value =
          "insert into shortlists (user_id, property_id, created_at)"
              + " values (:userId, :propertyId, :createdAt)"
              + " on duplicate key update user_id = user_id",
      nativeQuery = true)
  int insertIfAbsent(Long userId, Long propertyId, Instant createdAt);

  boolean existsByUserIdAndPropertyId(Long userId, Long propertyId);

  @Query(
      "select count(s) from ShortlistEntry s, Property p"
          + " where p.id = s.propertyId and s.userId = :userId and p.deletedAt is null")
  long countVisible(Long userId);

  /** Newest saved first (ix_shortlists_user_created); ties by property id. */
  @Query(
      value =
          "select s.propertyId from ShortlistEntry s, Property p"
              + " where p.id = s.propertyId and s.userId = :userId and p.deletedAt is null"
              + " order by s.createdAt desc, s.propertyId desc",
      countQuery =
          "select count(s) from ShortlistEntry s, Property p"
              + " where p.id = s.propertyId and s.userId = :userId and p.deletedAt is null")
  Page<Long> findVisiblePropertyIds(Long userId, Pageable pageable);

  /** Which of these listings the user shortlisted (one query per page). */
  @Query(
      "select s.propertyId from ShortlistEntry s"
          + " where s.userId = :userId and s.propertyId in :propertyIds")
  List<Long> findShortlisted(Long userId, Collection<Long> propertyIds);

  @Modifying(flushAutomatically = true)
  @Query("delete from ShortlistEntry s where s.userId = :userId and s.propertyId = :propertyId")
  int deleteEntry(Long userId, Long propertyId);
}
