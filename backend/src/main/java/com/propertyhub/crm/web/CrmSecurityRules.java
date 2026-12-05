package com.propertyhub.crm.web;

import com.propertyhub.shared.security.ModuleSecurityRules;
import com.propertyhub.shared.web.ApiPaths;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.stereotype.Component;

/**
 * Creating an enquiry is public (anonymous buyers prove their phone by OTP; a bearer token, when
 * sent, identifies the buyer). The enquiry lists need authentication (the default).
 */
@Component
public class CrmSecurityRules implements ModuleSecurityRules {

  @Override
  public void configure(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          registry) {
    registry
        .requestMatchers(HttpMethod.POST, ApiPaths.BASE + "/properties/*/enquiries")
        .permitAll();
  }
}
