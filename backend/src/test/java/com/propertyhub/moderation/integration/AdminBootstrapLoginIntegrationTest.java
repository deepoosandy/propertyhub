package com.propertyhub.moderation.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** QA (T-008): ADMIN_PHONES bootstrap through a real OTP login, idempotent, staff access. */
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = "app.identity.admin-phones=+919877700001, +919877700002")
class AdminBootstrapLoginIntegrationTest extends AbstractIntegrationTest {

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private CapturingOtpSender otpSender;

  private JsonNode login(String phone) throws Exception {
    JsonNode challenge =
        json.readTree(
            mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"LOGIN\"}"))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString());
    return json.readTree(
        mvc.perform(
                post("/api/v1/auth/otp/verify")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"challengeId\":\""
                            + challenge.get("challengeId").asText()
                            + "\",\"code\":\""
                            + otpSender.lastCode(phone)
                            + "\",\"client\":\"ANDROID\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  private static List<String> roles(JsonNode tokens) {
    List<String> roles = new ArrayList<>();
    tokens.get("user").get("roles").forEach(r -> roles.add(r.asText()));
    return roles;
  }

  private int roleRows(String phone) {
    return jdbc.queryForObject(
        "select count(*) from user_roles r join users u on u.id = r.user_id where u.phone = ?",
        Integer.class,
        phone);
  }

  @Test
  void configuredPhoneBecomesAdminAndModeratorIdempotently() throws Exception {
    JsonNode first = login("+919877700002");
    assertThat(roles(first)).containsExactlyInAnyOrder("USER", "ADMIN", "MODERATOR");
    assertThat(roleRows("+919877700002")).isEqualTo(3);

    // step past the OTP resend cooldown
    jdbc.update(
        "update otp_challenges set created_at = created_at - interval 1 hour where phone = ?",
        "+919877700002");
    JsonNode second = login("+919877700002");
    assertThat(roles(second)).containsExactlyInAnyOrder("USER", "ADMIN", "MODERATOR");
    assertThat(roleRows("+919877700002")).isEqualTo(3);

    String bearer = "Bearer " + second.get("accessToken").asText();
    mvc.perform(get("/api/v1/admin/moderation/properties").header("Authorization", bearer))
        .andExpect(status().isOk());
  }

  @Test
  void otherPhonesStayPlainUsers() throws Exception {
    JsonNode tokens = login("+919877700099");
    assertThat(roles(tokens)).containsExactly("USER");
    mvc.perform(
            get("/api/v1/admin/moderation/properties")
                .header("Authorization", "Bearer " + tokens.get("accessToken").asText()))
        .andExpect(status().isForbidden());
  }
}
