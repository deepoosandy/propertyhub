package com.propertyhub.media.application;

import com.propertyhub.shared.security.RateLimitRule;
import java.time.Duration;
import org.springframework.util.unit.DataSize;

final class MediaTestProperties {

  private MediaTestProperties() {}

  static MediaProperties defaults() {
    return new MediaProperties(
        DataSize.ofMegabytes(10),
        50_000_000L,
        0.82f,
        new MediaProperties.Variants(320, 640, 1280),
        "unused",
        "/media/",
        4,
        Duration.ofSeconds(10),
        new RateLimitRule(30, Duration.ofHours(1)));
  }
}
