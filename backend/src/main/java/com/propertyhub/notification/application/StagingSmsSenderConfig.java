package com.propertyhub.notification.application;

import com.propertyhub.shared.config.SmsMode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Staging without MSG91 credentials logs notification SMS instead of sending them. */
@Configuration(proxyBeanMethods = false)
@Profile("staging")
@Conditional(SmsMode.LoggedOnStaging.class)
class StagingSmsSenderConfig {

  @Bean
  SmsSender stagingLoggingSmsSender() {
    return new LoggingSmsSender();
  }
}
