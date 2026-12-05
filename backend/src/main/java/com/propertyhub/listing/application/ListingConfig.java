package com.propertyhub.listing.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ListingProperties.class, ListingExpiryProperties.class})
public class ListingConfig {}
