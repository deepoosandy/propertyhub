package com.propertyhub.listing.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import com.propertyhub.shared.web.ApiPaths;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/**
 * Search, the amenity catalogue and listing details are readable anonymously (the service hides
 * non-ACTIVE listings from everyone but the poster and moderators); every other listing endpoint
 * needs authentication.
 */
@Component
public class ListingSecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    registry
        .requestMatchers(
            HttpMethod.GET,
            ApiPaths.BASE + "/properties",
            ApiPaths.BASE + "/properties/*",
            ApiPaths.BASE + "/amenities")
        .permitAll();
  }
}
