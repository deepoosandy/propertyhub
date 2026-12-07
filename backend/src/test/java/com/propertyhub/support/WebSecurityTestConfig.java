package com.propertyhub.support;

import com.propertyhub.crm.web.CrmSecurityRules;
import com.propertyhub.identity.web.IdentitySecurityRules;
import com.propertyhub.listing.web.ListingSecurityRules;
import com.propertyhub.location.web.LocationSecurityRules;
import com.propertyhub.media.web.MediaSecurityRules;
import com.propertyhub.moderation.web.ModerationSecurityRules;
import com.propertyhub.shared.config.ClockConfig;
import com.propertyhub.shared.security.ProblemSecurityHandlers;
import com.propertyhub.shared.security.SecurityConfig;
import com.propertyhub.subscription.web.SubscriptionSecurityRules;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** Real security chain + module URL rules for {@code @WebMvcTest} slices. */
@TestConfiguration(proxyBeanMethods = false)
@Import({
  SecurityConfig.class,
  ProblemSecurityHandlers.class,
  ClockConfig.class,
  CrmSecurityRules.class,
  IdentitySecurityRules.class,
  ListingSecurityRules.class,
  LocationSecurityRules.class,
  MediaSecurityRules.class,
  ModerationSecurityRules.class,
  SubscriptionSecurityRules.class
})
public class WebSecurityTestConfig {}
