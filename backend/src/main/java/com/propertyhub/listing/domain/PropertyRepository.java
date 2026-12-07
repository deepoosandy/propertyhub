package com.propertyhub.listing.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Soft-deleted listings ({@code deleted_at} set) are invisible through these queries. */
public interface PropertyRepository extends JpaRepository<Property, Long> {

  Optional<Property> findByPublicIdAndDeletedAtIsNull(String publicId);

  /** Batch lookup by internal ids (enquiry lists). */
  List<Property> findByIdInAndDeletedAtIsNull(Collection<Long> ids);

  /** Batch lookup by public ids (crm: interested properties). */
  List<Property> findByPublicIdInAndDeletedAtIsNull(Collection<String> publicIds);

  Page<Property> findByPostedByUserIdAndDeletedAtIsNull(Long userId, Pageable pageable);

  Page<Property> findByPostedByUserIdAndStatusAndDeletedAtIsNull(
      Long userId, PropertyStatus status, Pageable pageable);

  /**
   * Locks every listing row of a poster ({@code SELECT ... FOR UPDATE}) so that concurrent submits
   * by the same poster are serialised before the free-listing limit is counted.
   */
  @Query(
      value = "select id from properties where posted_by_user_id = :userId for update",
      nativeQuery = true)
  List<Long> lockAllOfPoster(Long userId);

  long countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
      Long userId, Collection<PropertyStatus> statuses);

  /** Moderation queue (idx_review_queue). */
  Page<Property> findByStatusAndDeletedAtIsNull(PropertyStatus status, Pageable pageable);

  Page<Property> findByStatusAndCityIdAndDeletedAtIsNull(
      PropertyStatus status, Long cityId, Pageable pageable);

  /** One batch of ACTIVE, not deleted listings past their expiry (idx_expiry). */
  @Query(
      "select p.id from Property p where p.status = :status and p.expiresAt < :now"
          + " and p.deletedAt is null"
          + " order by p.expiresAt, p.id")
  List<Long> findIdsToExpire(PropertyStatus status, Instant now, Pageable batch);

  /**
   * ACTIVE → EXPIRED for the given ids, re-checking the condition so a concurrent change or a
   * second run is harmless; bumps {@code version} so concurrent optimistic writers fail.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update Property p set p.status = :expired, p.version = p.version + 1"
          + " where p.id in :ids and p.status = :active and p.expiresAt < :now"
          + " and p.deletedAt is null")
  int expire(Collection<Long> ids, PropertyStatus active, PropertyStatus expired, Instant now);

  /**
   * Atomic {@code enquiry_count + 1} (native: the counter is not mapped on the entity, and the
   * listing's {@code version} is left alone so a poster's concurrent edit does not conflict).
   */
  @Modifying
  @Query(
      value = "UPDATE properties SET enquiry_count = enquiry_count + 1 WHERE id = :id",
      nativeQuery = true)
  int incrementEnquiryCount(@Param("id") long id);

  /**
   * {@code featured_until = max(now, featured_until) + days} for a not-deleted listing, atomically
   * (native: the listing's {@code version} is left alone so a poster's concurrent edit does not
   * conflict). Returns the number of rows changed.
   */
  @Modifying
  @Query(
      value =
          "UPDATE properties SET featured_until = TIMESTAMPADD(SECOND, :seconds,"
              + " GREATEST(COALESCE(featured_until, :now), :now))"
              + " WHERE id = :id AND deleted_at IS NULL",
      nativeQuery = true)
  int extendFeatured(
      @Param("id") long id, @Param("now") Instant now, @Param("seconds") long seconds);

  @Query("select p.featuredUntil from Property p where p.id = :id")
  Instant findFeaturedUntil(@Param("id") long id);
}
