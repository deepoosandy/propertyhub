package com.propertyhub.subscription.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import com.propertyhub.shared.web.ApiPaths;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/**
 * Plan catalogue and the signature-checked payment webhook are public; plan administration is ADMIN
 * only (checked again in the service); everything else needs a login.
 */
@Component
public class SubscriptionSecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    registry
        .requestMatchers(HttpMethod.GET, ApiPaths.BASE + "/plans")
        .permitAll()
        // Payment gateway callbacks carry no user token: the service checks their signature.
        .requestMatchers(HttpMethod.POST, ApiPaths.BASE + "/payments/webhook/*")
        .permitAll()
        .requestMatchers(ApiPaths.BASE + "/admin/plans", ApiPaths.BASE + "/admin/plans/**")
        .hasRole("ADMIN");
  }
}
