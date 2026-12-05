package com.propertyhub.identity.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import com.propertyhub.shared.web.ApiPaths;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/**
 * Public auth endpoints (contract {@code security: []}); logout and /me need a bearer token; staff
 * user search is MODERATOR or ADMIN.
 */
@Component
public class IdentitySecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    String auth = ApiPaths.BASE + "/auth";
    registry
        .requestMatchers(
            HttpMethod.POST, auth + "/otp/request", auth + "/otp/verify", auth + "/refresh")
        .permitAll()
        .requestMatchers(ApiPaths.BASE + "/admin/users", ApiPaths.BASE + "/admin/users/**")
        .hasAnyRole("MODERATOR", "ADMIN");
  }
}
