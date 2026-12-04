package com.propertyhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PropertyHubApplication {

  public static void main(String[] args) {
    SpringApplication.run(PropertyHubApplication.class, args);
  }
}
