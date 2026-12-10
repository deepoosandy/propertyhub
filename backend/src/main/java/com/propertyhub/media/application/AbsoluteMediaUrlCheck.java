package com.propertyhub.media.application;

import java.net.URI;
import java.net.URISyntaxException;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Prod and staging fail fast unless {@code MEDIA_PUBLIC_BASE_URL} is an absolute http(s) URL: media
 * urls in API responses are {@code format: uri} and are used by the mobile app, which has no page
 * origin.
 */
@Component
@Profile("prod | staging")
class AbsoluteMediaUrlCheck implements InitializingBean {

  private final MediaProperties properties;

  AbsoluteMediaUrlCheck(MediaProperties properties) {
    this.properties = properties;
  }

  @Override
  public void afterPropertiesSet() {
    requireAbsolute(properties.publicBaseUrl());
  }

  static void requireAbsolute(String url) {
    try {
      URI uri = new URI(url);
      String scheme = uri.getScheme();
      if (uri.isAbsolute()
          && uri.getHost() != null
          && ("https".equals(scheme) || "http".equals(scheme))) {
        return;
      }
    } catch (URISyntaxException | NullPointerException e) {
      // fall through
    }
    throw new IllegalStateException(
        "MEDIA_PUBLIC_BASE_URL must be an absolute http(s) URL in prod, e.g."
            + " https://media.example.in/ (R2) or https://api.example.in/media/ (local storage)");
  }
}
