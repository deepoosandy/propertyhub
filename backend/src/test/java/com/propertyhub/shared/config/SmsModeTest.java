package com.propertyhub.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

class SmsModeTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(Logged.class, Msg91.class);

  @Test
  void stagingWithoutAuthKeyLogsSms() {
    runner
        .withPropertyValues("spring.profiles.active=staging", "app.sms.msg91.auth-key=")
        .run(ctx -> assertThat(ctx).hasBean("logged").doesNotHaveBean("msg91"));
  }

  @Test
  void stagingWithAuthKeySendsViaMsg91() {
    runner
        .withPropertyValues("spring.profiles.active=staging", "app.sms.msg91.auth-key=k")
        .run(ctx -> assertThat(ctx).hasBean("msg91").doesNotHaveBean("logged"));
  }

  @Test
  void prodAlwaysSendsViaMsg91EvenWithoutAuthKey() {
    runner
        .withPropertyValues("spring.profiles.active=prod")
        .run(ctx -> assertThat(ctx).hasBean("msg91").doesNotHaveBean("logged"));
  }

  @Test
  void prodWinsOverStagingWhenBothAreActive() {
    runner
        .withPropertyValues("spring.profiles.active=staging,prod", "app.sms.msg91.auth-key=")
        .run(ctx -> assertThat(ctx).hasBean("msg91").doesNotHaveBean("logged"));
  }

  @Configuration(proxyBeanMethods = false)
  @Conditional(SmsMode.LoggedOnStaging.class)
  static class Logged {
    @Bean
    String logged() {
      return "logged";
    }
  }

  @Configuration(proxyBeanMethods = false)
  @Conditional(SmsMode.SentViaMsg91.class)
  static class Msg91 {
    @Bean
    String msg91() {
      return "msg91";
    }
  }
}
