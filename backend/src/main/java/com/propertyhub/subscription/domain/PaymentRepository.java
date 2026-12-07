package com.propertyhub.subscription.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

  /** The payment row locked ({@code FOR UPDATE}) so confirm and webhook cannot both activate. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Payment p where p.publicId = :publicId")
  Optional<Payment> lockByPublicId(@Param("publicId") String publicId);

  /** Owner of a payment, read without locking (to take the user lock first). */
  @Query("select p.userId from Payment p where p.publicId = :publicId")
  Optional<Long> findUserIdByPublicId(@Param("publicId") String publicId);

  @Query("select p.userId from Payment p where p.gatewayOrderId = :orderId")
  Optional<Long> findUserIdByGatewayOrderId(@Param("orderId") String orderId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Payment p where p.gatewayOrderId = :orderId")
  Optional<Payment> lockByGatewayOrderId(@Param("orderId") String orderId);

  /** CREATED payments of the given purchases → FAILED with {@code reason}. */
  @Modifying(flushAutomatically = true)
  @Query(
      "update Payment p set p.status = :failed, p.failureReason = :reason,"
          + " p.version = p.version + 1 where p.subscriptionId in :subscriptionIds"
          + " and p.status = :created")
  int failCreated(
      @Param("subscriptionIds") Collection<Long> subscriptionIds,
      @Param("created") PaymentStatus created,
      @Param("failed") PaymentStatus failed,
      @Param("reason") String reason);

  /** CREATED payments older than the checkout TTL → FAILED (CHECKOUT_EXPIRED). */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update Payment p set p.status = :failed, p.failureReason = :reason,"
          + " p.version = p.version + 1 where p.status = :created and p.createdAt < :cutoff")
  int failStaleCreated(
      @Param("created") PaymentStatus created,
      @Param("failed") PaymentStatus failed,
      @Param("reason") String reason,
      @Param("cutoff") Instant cutoff);

  // ---- payment_webhook_events (idempotency; no entity needed)

  /**
   * Records a webhook event once: 1 = first time, 0 = already recorded (duplicate key on (gateway,
   * event_id), ignored; a concurrent duplicate waits for the first one's commit).
   */
  @Modifying
  @Query(
      value =
          "INSERT IGNORE INTO payment_webhook_events (gateway, event_id, event_type, payload, received_at)"
              + " VALUES ('RAZORPAY', :eventId, :eventType, :payload, :now)",
      nativeQuery = true)
  int recordWebhookEvent(
      @Param("eventId") String eventId,
      @Param("eventType") String eventType,
      @Param("payload") String payload,
      @Param("now") Instant now);
}
