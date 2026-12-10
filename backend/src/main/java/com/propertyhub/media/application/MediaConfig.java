package com.propertyhub.media.application;

import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** {@code app.media.storage}: {@code local} ({@link LocalFileStorage}) or {@code r2}. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MediaProperties.class)
public class MediaConfig {

  private static final Set<String> STORAGES = Set.of("local", "r2");

  public MediaConfig(@Value("${app.media.storage:local}") String storage) {
    if (!STORAGES.contains(storage)) {
      throw new IllegalStateException("app.media.storage must be local or r2, was: " + storage);
    }
  }
}
