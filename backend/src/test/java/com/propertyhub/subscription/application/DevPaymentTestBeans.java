package com.propertyhub.subscription.application;

import com.propertyhub.subscription.web.DevPaymentController;
import java.time.Clock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Registers the local-only dev payment beans in a test-profile context (a {@code @Bean} method
 * ignores the {@code @Profile("local")} on the class), so the simulation can be tested against
 * MySQL without the rest of the local profile.
 */
@TestConfiguration(proxyBeanMethods = false)
public class DevPaymentTestBeans {

  @Bean
  DevPaymentSimulator devPaymentSimulator(
      CheckoutService checkout, ActivationService activation, PlanService plans, Clock clock) {
    return new DevPaymentSimulator(checkout, activation, plans, clock);
  }

  @Bean
  DevPaymentController devPaymentController(DevPaymentSimulator simulator) {
    return new DevPaymentController(simulator);
  }
}
