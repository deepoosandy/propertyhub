package com.propertyhub.support;

import com.propertyhub.identity.application.OtpSender;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class IntegrationTestConfig {

  /** Container lifecycle follows the (cached) Spring context. */
  @Bean
  @ServiceConnection
  MySQLContainer<?> mysqlContainer() {
    return new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
        .withCommand(
            "--character-set-server=utf8mb4",
            "--collation-server=utf8mb4_0900_ai_ci",
            "--default-time-zone=+00:00");
  }

  @Bean
  CapturingOtpSender capturingOtpSender() {
    return new CapturingOtpSender();
  }

  /** Remembers the last OTP per phone instead of sending SMS. */
  public static class CapturingOtpSender implements OtpSender {

    private final Map<String, String> lastCodes = new ConcurrentHashMap<>();

    @Override
    public void send(
        String phone, String code, com.propertyhub.identity.domain.OtpPurpose purpose) {
      lastCodes.put(phone, code);
    }

    public String lastCode(String phone) {
      return lastCodes.get(phone);
    }
  }
}
