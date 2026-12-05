package com.propertyhub.notification.domain;

import com.propertyhub.notification.api.NotificationTarget;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

  /**
   * Due PENDING rows, locked for this transaction. SKIP LOCKED lets several dispatchers (instances)
   * work in parallel without picking the same row. Uses ix_notifications_status_scheduled.
   */
  @Query(
      value =
          "SELECT * FROM notifications WHERE status = 'PENDING' AND scheduled_at <= :now"
              + " ORDER BY scheduled_at, id LIMIT :limit FOR UPDATE SKIP LOCKED",
      nativeQuery = true)
  List<Notification> lockDue(@Param("now") Instant now, @Param("limit") int limit);

  /*
   * Inbox visibility: the user's IN_APP items whose scheduled_at has passed (future reminders stay
   * hidden until due). IN_APP rows are always stored SENT, so status is not checked.
   */

  /** Visible items, newest due first (ix_notifications_user_channel_scheduled). */
  @Query(
      value =
          "select n from Notification n where n.userId = :userId"
              + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
              + " and n.scheduledAt <= :now"
              + " and (:unreadOnly = false or n.readAt is null)"
              + " order by n.scheduledAt desc, n.id desc",
      countQuery =
          "select count(n) from Notification n where n.userId = :userId"
              + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
              + " and n.scheduledAt <= :now"
              + " and (:unreadOnly = false or n.readAt is null)")
  Page<Notification> findInbox(
      @Param("userId") long userId,
      @Param("unreadOnly") boolean unreadOnly,
      @Param("now") Instant now,
      Pageable pageable);

  /** Bell badge (ix_notifications_user_channel_read_scheduled). */
  @Query(
      "select count(n) from Notification n where n.userId = :userId and n.readAt is null"
          + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.scheduledAt <= :now")
  long countUnread(@Param("userId") long userId, @Param("now") Instant now);

  /** Id of one of the user's visible items (plain read, no lock). */
  @Query(
      "select n.id from Notification n where n.publicId = :publicId and n.userId = :userId"
          + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.scheduledAt <= :now")
  Optional<Long> findInboxItemId(
      @Param("publicId") String publicId, @Param("userId") long userId, @Param("now") Instant now);

  /** Ids of the user's visible unread items (plain read, no lock), ascending. */
  @Query(
      "select n.id from Notification n where n.userId = :userId and n.readAt is null"
          + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.scheduledAt <= :now"
          + " order by n.id")
  List<Long> findUnreadIds(@Param("userId") long userId, @Param("now") Instant now);

  /**
   * Conditional, idempotent read marker. Locks only primary-key rows (ascending), so single reads
   * and read-all never deadlock each other the way a secondary-index scan would.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Notification n set n.readAt = :now, n.updatedAt = :now, n.version = n.version + 1"
          + " where n.id in :ids and n.readAt is null")
  int markRead(@Param("ids") List<Long> ids, @Param("now") Instant now);

  /**
   * Not yet seen rows of a link target (ix_notifications_target). Does not clear the persistence
   * context: callers keep working with their loaded entities (notification rows are never loaded in
   * the same unit of work).
   */
  @Modifying(flushAutomatically = true)
  @Query(
      "delete from Notification n where n.targetType = :type and n.targetPublicId = :publicId"
          + " and (n.status = com.propertyhub.notification.domain.NotificationStatus.PENDING"
          + " or (n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.scheduledAt > :now))")
  int deleteUpcoming(
      @Param("type") NotificationTarget.Type type,
      @Param("publicId") String publicId,
      @Param("now") Instant now);
}
