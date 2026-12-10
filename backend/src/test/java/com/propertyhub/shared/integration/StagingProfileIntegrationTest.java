package com.propertyhub.shared.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.application.OtpSender;
import com.propertyhub.media.application.R2Storage;
import com.propertyhub.media.application.StoragePort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

/**
 * The real {@code staging} profile boots (no test profile beans) without MSG91 credentials: OTPs
 * are logged and the fixed OTP from the env signs in. Razorpay test keys are accepted.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    properties = {
      "app.security.jwt.secret=test-only-secret-key-0123456789-abcdefghijklmnopqrstuvwxyz",
      "app.cors.allowed-origins=https://staging.example",
      "app.media.public-base-url=https://staging.example/media/",
      "app.media.storage-root=${java.io.tmpdir}/propertyhub-staging-test-media",
      // staging defaults to R2; the client is built at startup but no upload happens here.
      "app.media.r2.account-id=0123456789abcdef0123456789abcdef",
      "app.media.r2.access-key-id=test-only-r2-key-id",
      "app.media.r2.secret-access-key=test-only-r2-secret",
      "app.media.r2.bucket=propertyhub-media-test",
      "app.identity.otp.dev-code=246810",
      "app.sms.msg91.auth-key=",
      "app.payment.razorpay.key-id=rzp_test_onlyfortests",
      "app.payment.razorpay.key-secret=test-only-razorpay-key-secret",
      "app.payment.razorpay.webhook-secret=test-only-razorpay-webhook-secret",
      "app.listing.expiry-job.cron=-",
      "app.notification.dispatcher.cron=-",
      "app.payment.lifecycle-job.cron=-",
      "app.payment.renewal-reminder-job.cron=-",
      "app.crm.daily-summary.cron=-"
    })
@AutoConfigureMockMvc
@ActiveProfiles("staging")
@Import(StagingProfileIntegrationTest.MysqlOnly.class)
class StagingProfileIntegrationTest {

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private OtpSender otpSender;
  @Autowired private StoragePort storage;

  @Test
  void stagingStoresMediaInR2ByDefault() {
    assertThat(storage).isInstanceOf(R2Storage.class);
  }

  @Test
  void stagingWithoutMsg91LogsOtpAndAcceptsFixedCode() throws Exception {
    assertThat(otpSender.getClass().getName()).contains("StagingOtpSenderConfig");

    String challenge =
        mvc.perform(
                post("/api/v1/auth/otp/request")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"phone\":\"+919811100001\",\"purpose\":\"LOGIN\"}"))
            .andExpect(status().isAccepted())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String challengeId = json.readTree(challenge).get("challengeId").asText();

    mvc.perform(
            post("/api/v1/auth/otp/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeId\":\"" + challengeId + "\",\"code\":\"246810\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty());
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class MysqlOnly {
    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
      return new MySQLContainer(DockerImageName.parse("mysql:8.4"))
          .withCommand(
              "--character-set-server=utf8mb4",
              "--collation-server=utf8mb4_0900_ai_ci",
              "--default-time-zone=+00:00");
    }
  }
}
