package com.propertyhub.location.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import com.propertyhub.shared.web.ApiPaths;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/**
 * City and locality lookups are public (contract: {@code security: []}); management is ADMIN-only.
 */
@Component
public class LocationSecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    registry
        .requestMatchers(HttpMethod.GET, ApiPaths.BASE + "/cities", ApiPaths.BASE + "/cities/**")
        .permitAll()
        .requestMatchers(ApiPaths.BASE + "/admin/cities", ApiPaths.BASE + "/admin/cities/**")
        .hasRole("ADMIN");
  }
}
