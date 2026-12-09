package com.propertyhub.subscription.application;

import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.subscription.application.PlanViews.SubscriptionView;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Local profile only, never in production: stands in for Razorpay so checkout can be tried end to
 * end. SUCCESS goes through the same settle path as a verified Checkout result (user lock, payment
 * lock, credit rule, REFUND_DUE); FAILURE marks an unpaid payment FAILED like {@code
 * payment.failed}.
 */
@Service
@Profile("local")
public class DevPaymentSimulator {

  private static final Logger log = LoggerFactory.getLogger(DevPaymentSimulator.class);

  /** Reason stored for a simulated failure, as the webhook's default. */
  static final String SIMULATED_FAILURE = "PAYMENT_FAILED";

  private final CheckoutService checkout;
  private final ActivationService activation;
  private final PlanService planService;
  private final Clock clock;

  DevPaymentSimulator(
      CheckoutService checkout,
      ActivationService activation,
      PlanService planService,
      Clock clock) {
    this.checkout = checkout;
    this.activation = activation;
    this.planService = planService;
    this.clock = clock;
  }

  public SubscriptionView simulate(CurrentUser caller, String paymentId, boolean success) {
    long userId = checkout.userId(caller);
    String gatewayPaymentId = "pay_sim_" + paymentId;
    checkout.withOwnPayment(
        userId,
        paymentId,
        payment -> {
          if (success) {
            activation.settle(payment, gatewayPaymentId, clock.instant());
          } else {
            payment.markFailed(gatewayPaymentId, SIMULATED_FAILURE);
          }
        });
    log.info(
        "event=payment_simulated paymentId={} outcome={} (local profile only)",
        paymentId,
        success ? "SUCCESS" : "FAILURE");
    return planService.subscriptionOf(userId);
  }
}
