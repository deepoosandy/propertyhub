package com.propertyhub.media.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/**
 * Uploads need any authenticated user (default rule). Stored variants are public images: Nginx
 * serves them in prod; the local profile serves them at {@code /media/**} (LocalMediaResources).
 */
@Component
public class MediaSecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    registry.requestMatchers(HttpMethod.GET, "/media/**").permitAll();
  }
}
