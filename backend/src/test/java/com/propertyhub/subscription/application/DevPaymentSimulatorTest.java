package com.propertyhub.subscription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.subscription.domain.Payment;
import com.propertyhub.subscription.domain.PaymentStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class DevPaymentSimulatorTest {

  private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
  private static final CurrentUser CALLER = new CurrentUser("01CALLER", Set.of("USER"));

  private final CheckoutService checkout = mock(CheckoutService.class);
  private final ActivationService activation = mock(ActivationService.class);
  private final PlanService plans = mock(PlanService.class);
  private final DevPaymentSimulator simulator =
      new DevPaymentSimulator(checkout, activation, plans, Clock.fixed(NOW, ZoneOffset.UTC));
  private final Payment payment = Payment.draft(7L, 99_900, 0).attach(1L, "order_1");

  @BeforeEach
  void ownPayment() {
    when(checkout.userId(CALLER)).thenReturn(7L);
    doAnswer(
            inv -> {
              inv.<Consumer<Payment>>getArgument(2).accept(payment);
              return null;
            })
        .when(checkout)
        .withOwnPayment(eq(7L), eq("P1"), any());
  }

  @Test
  void successUsesTheSameSettlePathAsAVerifiedPayment() {
    simulator.simulate(CALLER, "P1", true);
    verify(activation).settle(payment, "pay_sim_P1", NOW);
    verify(plans).subscriptionOf(7L);
  }

  @Test
  void failureMarksThePaymentFailedLikeTheWebhook() {
    simulator.simulate(CALLER, "P1", false);
    verify(activation, never()).settle(any(), any(), any());
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    assertThat(payment.getFailureReason()).isEqualTo("PAYMENT_FAILED");
  }

  @Test
  void existsOnlyInTheLocalProfile() {
    assertThat(DevPaymentSimulator.class.getAnnotation(Profile.class).value())
        .containsExactly("local");
    assertThat(
            com.propertyhub.subscription.web.DevPaymentController.class
                .getAnnotation(Profile.class)
                .value())
        .containsExactly("local");
  }
}
