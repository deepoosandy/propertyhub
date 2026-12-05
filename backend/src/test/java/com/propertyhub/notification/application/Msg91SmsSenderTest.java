package com.propertyhub.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class Msg91SmsSenderTest {

  private static final String URL = "https://msg91.test/api/v5/flow";
  private static final String PHONE = "+919876543210";

  private MockRestServiceServer server;
  private Msg91SmsSender sender;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    sender = new Msg91SmsSender(props("auth-key"), builder);
  }

  @Test
  void sendsFlowRequestWithTemplateAndVariables() {
    server
        .expect(requestTo(URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("authkey", "auth-key"))
        .andExpect(
            content()
                .json(
                    """
                    {"template_id":"flow-1","short_url":"0",
                     "recipients":[{"mobiles":"919876543210","propertyTitle":"Flat"}]}
                    """,
                    true))
        .andRespond(withSuccess("{\"type\":\"success\"}", MediaType.APPLICATION_JSON));

    sender.send(PHONE, "flow-1", Map.of("propertyTitle", "Flat"));

    server.verify();
  }

  @Test
  void payloadCannotOverrideTheRecipient() {
    server
        .expect(content().json("{\"recipients\":[{\"mobiles\":\"919876543210\"}]}"))
        .andRespond(withSuccess("{\"type\":\"success\"}", MediaType.APPLICATION_JSON));
    sender.send(PHONE, "flow-1", Map.of("mobiles", "910000000000"));
    server.verify();
  }

  @Test
  void blankTemplateIdIsPermanentWithoutCallingMsg91() {
    assertThatThrownBy(() -> sender.send(PHONE, "", Map.of()))
        .isInstanceOfSatisfying(
            SmsDeliveryException.class,
            e -> {
              assertThat(e.isPermanent()).isTrue();
              assertThat(e.getMessage()).isEqualTo("SMS_TEMPLATE_NOT_CONFIGURED");
            });
    server.verify();
  }

  @Test
  void clientErrorIsPermanentServerErrorAndRateLimitAreRetried() {
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
    assertFailure(true, "MSG91_HTTP_400");
    server.reset();
    server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
    assertFailure(false, "MSG91_HTTP_429");
    server.reset();
    server.expect(requestTo(URL)).andRespond(withServerError());
    assertFailure(false, "MSG91_HTTP_500");
  }

  @Test
  void providerRejectionIsRetried() {
    server
        .expect(requestTo(URL))
        .andRespond(
            withSuccess("{\"type\":\"error\",\"message\":\"x\"}", MediaType.APPLICATION_JSON));
    assertFailure(false, "MSG91_REJECTED");
  }

  @Test
  void transientMessagesWithRequestLikeWordsAreRetried() {
    for (String message :
        List.of(
            "authentication service unavailable",
            "mobile network busy",
            "flow execution failed, retry",
            "invalid response from upstream")) {
      assertThat(Msg91SmsSender.isPermanentRejection(message)).as(message).isFalse();
    }
  }

  @Test
  void requestErrorsReportedByMsg91AreNotRetried() {
    for (String message :
        List.of(
            "Invalid template id",
            "DLT template not approved",
            "Authentication failure",
            "Invalid mobile number",
            "Invalid authkey",
            "Unauthorized",
            "Invalid flow id")) {
      server.reset();
      server
          .expect(requestTo(URL))
          .andRespond(
              withSuccess(
                  "{\"type\":\"error\",\"message\":\"" + message + "\"}",
                  MediaType.APPLICATION_JSON));
      assertFailure(true, "MSG91_REJECTED_PERMANENT");
    }
  }

  @Test
  void unreachableProviderIsRetriedAndFlagged() {
    server
        .expect(requestTo(URL))
        .andRespond(request -> {
          throw new java.net.SocketTimeoutException("Read timed out");
        });
    assertFailure(false, SmsDeliveryException.UNREACHABLE);
  }

  @Test
  void toStringHidesSecretsAndPhones() {
    assertThat(props("secret-key").toString()).doesNotContain("secret-key").contains("***");
    assertThat(
            com.propertyhub.notification.api.NotificationRequest.sms(
                    1L, PHONE, "ENQUIRY_RECEIVED", Map.of("buyerName", "Asha"))
                .toString())
        .doesNotContain("9876543210")
        .doesNotContain("Asha")
        .contains("+91******3210")
        .contains("buyerName");
  }

  @Test
  void refusesToStartWithoutAuthKey() {
    assertThatThrownBy(() -> new Msg91SmsSender(props(" "), RestClient.builder()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("MSG91_AUTH_KEY");
  }

  @Test
  void loggingSenderNeverFails() {
    assertThatCode(() -> new LoggingSmsSender().send(PHONE, "", Map.of("k", "v")))
        .doesNotThrowAnyException();
  }

  private void assertFailure(boolean permanent, String message) {
    assertThatThrownBy(() -> sender.send(PHONE, "flow-1", Map.of()))
        .isInstanceOfSatisfying(
            SmsDeliveryException.class,
            e -> {
              assertThat(e.isPermanent()).isEqualTo(permanent);
              assertThat(e.getMessage()).isEqualTo(message);
            });
  }

  private static Msg91SmsProperties props(String authKey) {
    return new Msg91SmsProperties(
        "https://msg91.test", authKey, Duration.ofSeconds(3), Duration.ofSeconds(5));
  }
}
