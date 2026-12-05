package com.propertyhub.shared.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables {@code @Scheduled} jobs for all modules (listing expiry, notification dispatcher). Pool
 * size: {@code spring.task.scheduling.pool.size}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SchedulingConfig {}
