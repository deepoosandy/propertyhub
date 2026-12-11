package com.propertyhub.subscription.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

  /** ACTIVE or SCHEDULED purchases of a user that have not ended, by start. */
  @Query(
      "select s from Subscription s join fetch s.plan where s.userId = :userId"
          + " and s.status in :statuses and s.endsAt > :now order by s.startsAt, s.id")
  List<Subscription> findRunning(
      @Param("userId") long userId,
      @Param("statuses") Collection<SubscriptionStatus> statuses,
      @Param("now") Instant now);

  /**
   * Locks every purchase row of a user ({@code SELECT ... FOR UPDATE}), so activations of the same
   * user are serialised (each pending purchase is one of these rows).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select s from Subscription s where s.userId = :userId and s.status in :statuses"
          + " order by s.id")
  List<Subscription> lockOfUser(
      @Param("userId") long userId, @Param("statuses") Collection<SubscriptionStatus> statuses);

  /** Rows that take part in activation: running, scheduled and pending purchases. */
  default List<Subscription> lockAllOfUser(long userId) {
    return lockOfUser(
        userId,
        List.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.SCHEDULED,
            SubscriptionStatus.PENDING_PAYMENT));
  }

  /**
   * Users with unpaid checkouts older than the TTL (REQ-005 r8, decision B); the lifecycle job
   * cancels them one user at a time under the user lock.
   */
  @Query(
      "select distinct s.userId from Subscription s where s.status = :pending"
          + " and s.createdAt < :cutoff")
  List<Long> findUsersWithStalePending(
      @Param("pending") SubscriptionStatus pending, @Param("cutoff") Instant cutoff, Pageable page);

  /**
   * ACTIVE purchases that have ended → EXPIRED; re-checks the condition, so reruns are harmless.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update Subscription s set s.status = :expired, s.version = s.version + 1"
          + " where s.status = :active and s.endsAt <= :now")
  int expireEnded(
      @Param("active") SubscriptionStatus active,
      @Param("expired") SubscriptionStatus expired,
      @Param("now") Instant now);

  /** SCHEDULED purchases whose start has come → ACTIVE (or EXPIRED if already over). */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update Subscription s set s.status = :active, s.version = s.version + 1"
          + " where s.status = :scheduled and s.startsAt <= :now and s.endsAt > :now")
  int startDue(
      @Param("scheduled") SubscriptionStatus scheduled,
      @Param("active") SubscriptionStatus active,
      @Param("now") Instant now);

  /**
   * Running paid PLANs ending within {@code (now, horizon]}, not reminded yet and with no later
   * plan of the user lined up after them (an extension or a scheduled plan).
   */
  @Query(
      "select s.id from Subscription s where s.plan.kind = :plan and s.status = :active"
          + " and s.reminderSentAt is null and s.endsAt > :now and s.endsAt <= :horizon"
          + " and not exists (select n.id from Subscription n where n.userId = s.userId"
          + " and n.id <> s.id and n.plan.kind = :plan and n.status in :running"
          + " and n.endsAt > s.endsAt) order by s.endsAt, s.id")
  List<Long> findReminderDue(
      @Param("plan") PlanKind plan,
      @Param("active") SubscriptionStatus active,
      @Param("running") Collection<SubscriptionStatus> running,
      @Param("now") Instant now,
      @Param("horizon") Instant horizon,
      Pageable batch);

  /** Claims the renewal reminder of one purchase; 1 = claimed by this call. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update Subscription s set s.reminderSentAt = :now"
          + " where s.id = :id and s.reminderSentAt is null")
  int claimReminder(@Param("id") long id, @Param("now") Instant now);

  // ---- subscription_accounts (per-user lock row; no entity needed)

  /** Creates the user's lock row if missing (run in its own short transaction). */
  @Modifying
  @Query(
      value = "INSERT IGNORE INTO subscription_accounts (user_id) VALUES (:userId)",
      nativeQuery = true)
  int createAccount(@Param("userId") long userId);

  /** Plain (non-locking) read: whether the user's lock row exists. */
  @Query(
      value = "SELECT COUNT(*) FROM subscription_accounts WHERE user_id = :userId",
      nativeQuery = true)
  long countAccount(@Param("userId") long userId);

  /** Locks the user's row ({@code FOR UPDATE}); empty when it does not exist yet. */
  @Query(
      value = "SELECT user_id FROM subscription_accounts WHERE user_id = :userId FOR UPDATE",
      nativeQuery = true)
  List<Long> lockAccount(@Param("userId") long userId);

  // ---- featured_uses (broker monthly allowance; no entity needed)

  /** Locks the user's uses of a month, including the gap, so concurrent uses are serialised. */
  @Query(
      value =
          "SELECT property_id FROM featured_uses WHERE user_id = :userId AND month = :month FOR UPDATE",
      nativeQuery = true)
  List<Long> lockFeaturedUses(@Param("userId") long userId, @Param("month") LocalDate month);

  /** Listings featured with the allowance in {@code month} (same count the allowance uses). */
  @Query(
      value = "SELECT COUNT(*) FROM featured_uses WHERE user_id = :userId AND month = :month",
      nativeQuery = true)
  long countFeaturedUses(@Param("userId") long userId, @Param("month") LocalDate month);

  /**
   * The user's paid PLANs that ended in {@code (since, now]}, latest first (ACTIVE included: the
   * lifecycle job may not have expired them yet). Served by (user_id, status, ends_at).
   */
  @Query(
      "select s from Subscription s join fetch s.plan p where s.userId = :userId"
          + " and p.kind = :plan and s.status in :statuses and s.endsAt > :since"
          + " and s.endsAt <= :now order by s.endsAt desc, s.id desc")
  List<Subscription> findEndedPlans(
      @Param("userId") long userId,
      @Param("plan") PlanKind plan,
      @Param("statuses") Collection<SubscriptionStatus> statuses,
      @Param("since") Instant since,
      @Param("now") Instant now,
      Pageable page);

  @Modifying
  @Query(
      value =
          "INSERT INTO featured_uses (user_id, property_id, month, created_at)"
              + " VALUES (:userId, :propertyId, :month, :now)",
      nativeQuery = true)
  int insertFeaturedUse(
      @Param("userId") long userId,
      @Param("propertyId") long propertyId,
      @Param("month") LocalDate month,
      @Param("now") Instant now);
}
