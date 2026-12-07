package com.propertyhub.subscription.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({SubscriptionProperties.class, PaymentProperties.class})
public class SubscriptionConfig {}
