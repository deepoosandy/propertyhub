package com.propertyhub.media.application;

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
        "/media/");
  }
}
