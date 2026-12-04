package com.propertyhub.shared.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Browser origins allowed for CORS and for the refresh-cookie Origin check (env driven). */
@ConfigurationProperties("app.cors")
public record CorsProperties(List<String> allowedOrigins) {

  public CorsProperties {
    allowedOrigins =
        allowedOrigins == null
            ? List.of()
            : allowedOrigins.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
  }

  public boolean isAllowed(String origin) {
    return origin != null && allowedOrigins.contains(origin);
  }
}
