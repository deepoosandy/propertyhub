package com.propertyhub.notification.domain;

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

  /** A user's delivered in-app items, newest first (ix_notifications_user_channel_created). */
  @Query(
      value =
          "select n from Notification n where n.userId = :userId"
              + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
              + " and n.status = com.propertyhub.notification.domain.NotificationStatus.SENT"
              + " and (:unreadOnly = false or n.readAt is null)"
              + " order by n.createdAt desc, n.id desc",
      countQuery =
          "select count(n) from Notification n where n.userId = :userId"
              + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
              + " and n.status = com.propertyhub.notification.domain.NotificationStatus.SENT"
              + " and (:unreadOnly = false or n.readAt is null)")
  Page<Notification> findInbox(
      @Param("userId") long userId, @Param("unreadOnly") boolean unreadOnly, Pageable pageable);

  /** Bell badge (ix_notifications_user_read). */
  @Query(
      "select count(n) from Notification n where n.userId = :userId and n.readAt is null"
          + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.status = com.propertyhub.notification.domain.NotificationStatus.SENT")
  long countUnread(@Param("userId") long userId);

  @Query(
      "select n from Notification n where n.publicId = :publicId and n.userId = :userId"
          + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.status = com.propertyhub.notification.domain.NotificationStatus.SENT")
  Optional<Notification> findInboxItem(
      @Param("publicId") String publicId, @Param("userId") long userId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update Notification n set n.readAt = :now, n.updatedAt = :now, n.version = n.version + 1"
          + " where n.userId = :userId and n.readAt is null"
          + " and n.channel = com.propertyhub.notification.api.NotificationChannel.IN_APP"
          + " and n.status = com.propertyhub.notification.domain.NotificationStatus.SENT")
  int markAllRead(@Param("userId") long userId, @Param("now") Instant now);
}
