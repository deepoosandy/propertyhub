package com.propertyhub.crm.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Lost reasons come only from configuration: missing or empty fails startup. */
class CrmPropertiesTest {

  @Configuration
  @EnableConfigurationProperties(CrmProperties.class)
  static class Config {}

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(Config.class)
          .withPropertyValues(
              "app.crm.enquiry-repeat-window=24h",
              "app.crm.rate-limit.enquiry-per-ip.limit=30",
              "app.crm.rate-limit.enquiry-per-ip.window=1h",
              "app.crm.rate-limit.enquiry-per-phone.limit=10",
              "app.crm.rate-limit.enquiry-per-phone.window=1h");

  @Test
  void bindsConfiguredLostReasons() {
    runner
        .withPropertyValues("app.crm.lost-reasons=BUDGET_MISMATCH,OTHER")
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          assertThat(ctx.getBean(CrmProperties.class).lostReasons())
              .containsExactly("BUDGET_MISMATCH", "OTHER");
        });
  }

  @Test
  void failsStartupWithoutLostReasons() {
    runner.run(ctx -> assertThat(ctx).hasFailed());
  }

  @Test
  void failsStartupWithEmptyLostReasons() {
    runner.withPropertyValues("app.crm.lost-reasons=").run(ctx -> assertThat(ctx).hasFailed());
  }
}
