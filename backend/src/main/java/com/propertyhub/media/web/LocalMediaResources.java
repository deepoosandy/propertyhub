package com.propertyhub.media.web;

import com.propertyhub.media.application.MediaProperties;
import java.nio.file.Path;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Local development only: serve stored variants so the dev web app can show them. */
@Configuration(proxyBeanMethods = false)
@Profile("local")
public class LocalMediaResources implements WebMvcConfigurer {

  private final MediaProperties properties;

  public LocalMediaResources(MediaProperties properties) {
    this.properties = properties;
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    String location = Path.of(properties.storageRoot()).toAbsolutePath().normalize().toUri() + "";
    registry
        .addResourceHandler("/media/**")
        .addResourceLocations(location.endsWith("/") ? location : location + "/");
  }
}
