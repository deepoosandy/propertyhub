package com.propertyhub.shared.security;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

/**
 * Lets each module declare URL rules (typically its public endpoints) without {@code shared}
 * knowing module paths. Everything not matched requires authentication.
 */
public interface ModuleSecurityRules {

  void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry);
}
