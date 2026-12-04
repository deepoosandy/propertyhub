package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.propertyhub.identity.domain.OtpPurpose;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class Msg91OtpSenderTest {

  private static final String URL = "https://msg91.test/api/v5/flow";

  private MockRestServiceServer server;
  private Msg91OtpSender sender;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    sender = new Msg91OtpSender(props("auth-key", "tmpl-1"), builder);
  }

  @Test
  void sendsFlowRequestWithTemplateAndCode() {
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("authkey", "auth-key"))
        .andExpect(
            content()
                .json(
                    """
                    {"template_id":"tmpl-1","short_url":"0",
                     "recipients":[{"mobiles":"919876543210","otp":"123456"}]}
                    """,
                    true))
        .andRespond(
            withSuccess(
                "{\"type\":\"success\",\"message\":\"req-1\"}", MediaType.APPLICATION_JSON));

    sender.send("+919876543210", "123456", OtpPurpose.LOGIN);

    server.verify();
  }

  @Test
  void providerErrorResponseFailsDelivery() {
    server
        .expect(requestTo(URL))
        .andRespond(
            withSuccess(
                "{\"type\":\"error\",\"message\":\"Invalid template\"}",
                MediaType.APPLICATION_JSON));

    assertThatThrownBy(() -> sender.send("+919876543210", "123456", OtpPurpose.LOGIN))
        .isInstanceOf(OtpDeliveryException.class);
  }

  @Test
  void httpFailureFailsDelivery() {
    server.expect(requestTo(URL)).andRespond(withServerError());

    assertThatThrownBy(() -> sender.send("+919876543210", "123456", OtpPurpose.LOGIN))
        .isInstanceOf(OtpDeliveryException.class);
  }

  @Test
  void refusesToStartWithoutCredentials() {
    assertThatThrownBy(() -> new Msg91OtpSender(props("", "tmpl-1"), RestClient.builder()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("MSG91_AUTH_KEY");
    assertThatThrownBy(() -> new Msg91OtpSender(props("key", " "), RestClient.builder()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("MSG91_OTP_TEMPLATE_ID");
  }

  private static Msg91Properties props(String authKey, String templateId) {
    return new Msg91Properties(
        "https://msg91.test",
        authKey,
        templateId,
        "otp",
        Duration.ofSeconds(3),
        Duration.ofSeconds(5));
  }
}
