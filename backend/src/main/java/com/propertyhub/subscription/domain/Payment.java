package com.propertyhub.subscription.domain;

import com.propertyhub.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One checkout = one Razorpay order (ADR-011). {@code publicId} is the API {@code paymentId} and
 * the Razorpay receipt. No card or UPI data is ever stored.
 */
@Entity
@Table(name = "payments")
public class Payment extends BaseEntity {

  public static final String GATEWAY_RAZORPAY = "RAZORPAY";
  public static final String CURRENCY_INR = "INR";
  public static final String REFUND_DUE_REASON = "REFUND_DUE";

  /** failure_reason of a checkout that timed out or was replaced before payment (REQ-005 r8). */
  public static final String CHECKOUT_EXPIRED = "CHECKOUT_EXPIRED";

  public static final String CHECKOUT_REPLACED = "CHECKOUT_REPLACED";

  @Column(name = "subscription_id", nullable = false, updatable = false)
  private Long subscriptionId;

  @Column(name = "user_id", nullable = false, updatable = false)
  private Long userId;

  @Column(name = "amount_paise", nullable = false, updatable = false)
  private long amountPaise;

  /** Credit quoted at checkout; replaced by the credit applied when the payment is settled. */
  @Column(name = "credit_paise", nullable = false)
  private long creditPaise;

  @Column(name = "currency", nullable = false, updatable = false, length = 3)
  private String currency = CURRENCY_INR;

  @Column(name = "gateway", nullable = false, updatable = false, length = 16)
  private String gateway = GATEWAY_RAZORPAY;

  @Column(name = "gateway_order_id", nullable = false, updatable = false, length = 64)
  private String gatewayOrderId;

  @Column(name = "gateway_payment_id", length = 64)
  private String gatewayPaymentId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private PaymentStatus status;

  @Column(name = "failure_reason")
  private String failureReason;

  @Column(name = "paid_at")
  private Instant paidAt;

  protected Payment() {}

  /**
   * A payment not stored yet: its {@code publicId} goes to the gateway as the order receipt first,
   * then {@link #attach} links the subscription and the gateway order before saving.
   */
  public static Payment draft(long userId, long amountPaise, long creditPaise) {
    if (amountPaise <= 0) {
      throw new IllegalArgumentException("a payment must charge something");
    }
    Payment p = new Payment();
    p.userId = userId;
    p.amountPaise = amountPaise;
    p.creditPaise = creditPaise;
    p.status = PaymentStatus.CREATED;
    return p;
  }

  public Payment attach(long subscriptionId, String gatewayOrderId) {
    this.subscriptionId = subscriptionId;
    this.gatewayOrderId = gatewayOrderId;
    return this;
  }

  public void markPaid(String gatewayPaymentId, Instant now) {
    markPaid(gatewayPaymentId, now, creditPaise);
  }

  /** Paid and applied with {@code creditAppliedPaise} of upgrade credit. */
  public void markPaid(String gatewayPaymentId, Instant now, long creditAppliedPaise) {
    this.gatewayPaymentId = gatewayPaymentId;
    this.status = PaymentStatus.PAID;
    this.paidAt = now;
    this.creditPaise = creditAppliedPaise;
    this.failureReason = null;
  }

  /** Captured but not applied (REQ-005 r8): the admin refunds it. */
  public void markRefundDue(String gatewayPaymentId, Instant now) {
    this.gatewayPaymentId = gatewayPaymentId;
    this.status = PaymentStatus.REFUND_DUE;
    this.paidAt = now;
    this.failureReason = REFUND_DUE_REASON;
  }

  /** Captured already (applied or to be refunded): later signals change nothing. */
  public boolean isSettled() {
    return status == PaymentStatus.PAID || status == PaymentStatus.REFUND_DUE;
  }

  /** A failed attempt; a later successful attempt on the same order may still pay it. */
  public void markFailed(String gatewayPaymentId, String reason) {
    if (isSettled()) {
      return;
    }
    this.status = PaymentStatus.FAILED;
    this.failureReason =
        reason == null ? null : reason.substring(0, Math.min(255, reason.length()));
    if (this.gatewayPaymentId == null) {
      this.gatewayPaymentId = gatewayPaymentId;
    }
  }

  public Long getSubscriptionId() {
    return subscriptionId;
  }

  public Long getUserId() {
    return userId;
  }

  public long getAmountPaise() {
    return amountPaise;
  }

  public long getCreditPaise() {
    return creditPaise;
  }

  public String getCurrency() {
    return currency;
  }

  public String getGateway() {
    return gateway;
  }

  public String getGatewayOrderId() {
    return gatewayOrderId;
  }

  public String getGatewayPaymentId() {
    return gatewayPaymentId;
  }

  public PaymentStatus getStatus() {
    return status;
  }

  public String getFailureReason() {
    return failureReason;
  }

  public Instant getPaidAt() {
    return paidAt;
  }
}
