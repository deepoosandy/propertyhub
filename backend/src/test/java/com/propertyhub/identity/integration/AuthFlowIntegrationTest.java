package com.propertyhub.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** End-to-end OTP login, /me, token rotation and reuse detection against MySQL. */
@Testcontainers(disabledWithoutDocker = true)
class AuthFlowIntegrationTest extends AbstractIntegrationTest {

  private static final String ORIGIN = "http://localhost:5173";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private CapturingOtpSender otpSender;

  private JsonNode login(String phone, String client) throws Exception {
    JsonNode challenge =
        body(
            mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"LOGIN\"}"))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse());
    String code = otpSender.lastCode(phone);
    assertThat(code).matches("^[0-9]{6}$");
    String clientField = client == null ? "" : ",\"client\":\"" + client + "\"";
    return body(
        mvc.perform(
                post("/api/v1/auth/otp/verify")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"challengeId\":\""
                            + challenge.get("challengeId").asText()
                            + "\",\"code\":\""
                            + code
                            + "\""
                            + clientField
                            + "}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse());
  }

  private JsonNode body(MockHttpServletResponse response) throws Exception {
    return json.readTree(response.getContentAsString());
  }

  private String bearer(JsonNode tokens) {
    return "Bearer " + tokens.get("accessToken").asText();
  }

  @Test
  void mobileLoginRotationAndReuseDetection() throws Exception {
    JsonNode tokens = login("+919811111111", "ANDROID");
    assertThat(tokens.get("user").get("roles").get(0).asText()).isEqualTo("USER");
    String firstRefresh = tokens.get("refreshToken").asText();

    mvc.perform(get("/api/v1/me").header("Authorization", bearer(tokens)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value("+919811111111"));

    JsonNode rotated =
        body(
            mvc.perform(
                    post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + firstRefresh + "\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse());
    String secondRefresh = rotated.get("refreshToken").asText();
    assertThat(secondRefresh).isNotEqualTo(firstRefresh);

    // Replaying the rotated token revokes the whole family ...
    mvc.perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + firstRefresh + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REUSED"));
    // ... so the legitimately rotated token is dead too.
    mvc.perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + secondRefresh + "\"}"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_INVALID"));
  }

  @Test
  void webLoginUsesCookieAndLogoutRevokesIt() throws Exception {
    String phone = "+919822222222";
    MockHttpServletResponse otp =
        mvc.perform(
                post("/api/v1/auth/otp/request")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"phone\":\"" + phone + "\",\"purpose\":\"LOGIN\"}"))
            .andReturn()
            .getResponse();
    String challengeId = body(otp).get("challengeId").asText();
    MockHttpServletResponse verified =
        mvc.perform(
                post("/api/v1/auth/otp/verify")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"challengeId\":\""
                            + challengeId
                            + "\",\"code\":\""
                            + otpSender.lastCode(phone)
                            + "\",\"client\":\"WEB\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.refreshToken").doesNotExist())
            .andReturn()
            .getResponse();
    Cookie cookie = verified.getCookie("refresh_token");
    assertThat(cookie).isNotNull();
    assertThat(cookie.isHttpOnly()).isTrue();
    JsonNode tokens = body(verified);

    MockHttpServletResponse refreshed =
        mvc.perform(post("/api/v1/auth/refresh").header("Origin", ORIGIN).cookie(cookie))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    Cookie rotatedCookie = refreshed.getCookie("refresh_token");
    assertThat(rotatedCookie.getValue()).isNotEqualTo(cookie.getValue());

    mvc.perform(
            post("/api/v1/auth/logout")
                .header("Authorization", bearer(tokens))
                .header("Origin", ORIGIN)
                .cookie(rotatedCookie))
        .andExpect(status().isNoContent());
    mvc.perform(post("/api/v1/auth/refresh").header("Origin", ORIGIN).cookie(rotatedCookie))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void wrongCodeThenLockout() throws Exception {
    String phone = "+919833333333";
    String challengeId =
        body(mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"LOGIN\"}"))
                .andReturn()
                .getResponse())
            .get("challengeId")
            .asText();
    String wrong = otpSender.lastCode(phone).equals("000000") ? "111111" : "000000";
    for (int i = 0; i < 5; i++) {
      mvc.perform(
              post("/api/v1/auth/otp/verify")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"challengeId\":\"" + challengeId + "\",\"code\":\"" + wrong + "\"}"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    }
    mvc.perform(
            post("/api/v1/auth/otp/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"challengeId\":\""
                        + challengeId
                        + "\",\"code\":\""
                        + otpSender.lastCode(phone)
                        + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
  }

  @Test
  void profileAndBrokerProfileRoundTrip() throws Exception {
    JsonNode tokens = login("+919844444444", "IOS");

    mvc.perform(
            patch("/api/v1/me")
                .header("Authorization", bearer(tokens))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"fullName\":\"Asha Verma\",\"email\":\"asha@example.com\","
                        + "\"preferredCity\":\"lucknow\",\"preferredLanguage\":\"hi\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.preferredCity").value("lucknow"))
        .andExpect(jsonPath("$.preferredLanguage").value("hi"));

    mvc.perform(
            put("/api/v1/me/broker-profile")
                .header("Authorization", bearer(tokens))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"agencyName\":\"Awadh Realty\","
                        + "\"operatingCities\":[\"lucknow\",\"balrampur\"],\"yearsExperience\":4}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"))
        .andExpect(jsonPath("$.operatingCities[1]").value("balrampur"));

    mvc.perform(get("/api/v1/me").header("Authorization", bearer(tokens)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fullName").value("Asha Verma"))
        .andExpect(jsonPath("$.brokerProfile.agencyName").value("Awadh Realty"))
        .andExpect(jsonPath("$.brokerProfile.operatingCities.length()").value(2))
        // saving the broker profile makes the account a BROKER (pending verification)
        .andExpect(jsonPath("$.roles", org.hamcrest.Matchers.hasItem("BROKER")));

    // a pending broker is a broker, so the CRM answers "not verified yet", not "brokers only"
    mvc.perform(get("/api/v1/crm/dashboard").header("Authorization", bearer(tokens)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CRM_BROKER_NOT_VERIFIED"))
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
  }
}
