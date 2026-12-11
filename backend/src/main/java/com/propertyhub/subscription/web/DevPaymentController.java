package com.propertyhub.subscription.web;

import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.subscription.application.DevPaymentSimulator;
import com.propertyhub.subscription.application.PlanViews.PaymentResultView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Simulated payment outcome (contract tag Dev). Local profile only; never available in production:
 * outside {@code local} this controller is not registered, so the path answers 404. Needs a login
 * (default rule); the service checks the payment is the caller's.
 */
@RestController
@Profile("local")
public class DevPaymentController {

  /** Contract PaymentSimulation. */
  public enum Outcome {
    SUCCESS,
    FAILURE
  }

  /** Contract PaymentSimulation. */
  public record SimulationBody(@NotNull Outcome outcome) {}

  private final DevPaymentSimulator simulator;

  public DevPaymentController(DevPaymentSimulator simulator) {
    this.simulator = simulator;
  }

  @PostMapping(ApiPaths.BASE + "/dev/payments/{paymentId}/simulate")
  public PaymentResultView simulate(
      CurrentUser user,
      @PathVariable @Size(max = 26) String paymentId,
      @Valid @RequestBody SimulationBody body) {
    return simulator.simulate(user, paymentId, body.outcome() == Outcome.SUCCESS);
  }
}
