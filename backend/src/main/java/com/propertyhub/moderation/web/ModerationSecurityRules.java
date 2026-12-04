package com.propertyhub.moderation.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import com.propertyhub.shared.web.ApiPaths;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/** Listing moderation: MODERATOR or ADMIN. Broker verification: ADMIN only. */
@Component
public class ModerationSecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    registry
        .requestMatchers(ApiPaths.BASE + "/admin/moderation/**")
        .hasAnyRole("MODERATOR", "ADMIN")
        .requestMatchers(ApiPaths.BASE + "/admin/brokers/**")
        .hasRole("ADMIN");
  }
}
