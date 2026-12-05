package com.propertyhub.identity.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.application.AdminUserQuery;
import com.propertyhub.identity.application.AdminUserService;
import com.propertyhub.identity.application.AdminUserView;
import com.propertyhub.identity.application.BrokerProfileView;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.VerificationStatus;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.support.WebSecurityTestConfig;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(AdminUserController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class AdminUserControllerWebTest {

  private static final String URL = "/api/v1/admin/users";

  private static final AdminUserView ASHA =
      new AdminUserView(
          "01ASHA",
          "Asha",
          "+919876541234",
          null,
          List.of("BROKER", "USER"),
          "lucknow",
          "hi",
          null,
          new BrokerProfileView(
              "Awadh Realty", null, null, List.of("lucknow", "balrampur"), 5, null, "PENDING"),
          true,
          Instant.parse("2026-12-01T10:15:30Z"));

  @Autowired private MockMvc mvc;
  @MockitoBean private AdminUserService adminUsers;

  private static RequestPostProcessor as(String role) {
    return jwt()
        .jwt(j -> j.subject("01STAFF"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  @Test
  void anonymousIsUnauthorized() throws Exception {
    mvc.perform(get(URL))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(adminUsers);
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER", "BROKER"})
  void nonStaffIsForbidden(String role) throws Exception {
    mvc.perform(get(URL).with(as(role)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    verifyNoInteractions(adminUsers);
  }

  @ParameterizedTest
  @ValueSource(strings = {"MODERATOR", "ADMIN"})
  void staffGetsContractShapedPage(String role) throws Exception {
    when(adminUsers.search(any(), any(), eq(0), eq(20)))
        .thenReturn(new PageResponse<>(List.of(ASHA), 0, 20, 1, 1));

    mvc.perform(get(URL).with(as(role)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(20))
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.totalPages").value(1))
        .andExpect(jsonPath("$.items[0].id").value("01ASHA"))
        .andExpect(jsonPath("$.items[0].phone").value("+919876541234"))
        .andExpect(jsonPath("$.items[0].email").doesNotExist())
        .andExpect(jsonPath("$.items[0].roles[0]").value("BROKER"))
        .andExpect(jsonPath("$.items[0].active").value(true))
        .andExpect(jsonPath("$.items[0].createdAt").value("2026-12-01T10:15:30Z"))
        .andExpect(jsonPath("$.items[0].brokerProfile.operatingCities[1]").value("balrampur"))
        .andExpect(jsonPath("$.items[0].brokerProfile.verificationStatus").value("PENDING"));
  }

  @Test
  void passesFiltersAndPaging() throws Exception {
    when(adminUsers.search(any(), any(), eq(3), eq(50)))
        .thenReturn(new PageResponse<>(List.of(), 3, 50, 0, 0));

    mvc.perform(
            get(URL)
                .param("q", "Asha")
                .param("role", "BROKER")
                .param("brokerVerification", "PENDING")
                .param("page", "3")
                .param("size", "50")
                .with(as("ADMIN")))
        .andExpect(status().isOk());
    verify(adminUsers)
        .search(
            any(),
            eq(new AdminUserQuery("Asha", Role.BROKER, VerificationStatus.PENDING)),
            eq(3),
            eq(50));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "q=ab",
        "size=51",
        "size=0",
        "page=-1",
        "role=OWNER",
        "brokerVerification=NONE",
        "page=201&size=50"
      })
  void invalidParametersAreValidationProblems(String query) throws Exception {
    mvc.perform(get(URL + "?" + query).with(as("ADMIN")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").exists());
    verifyNoInteractions(adminUsers);
  }

  @Test
  void tooLongQueryIsRejected() throws Exception {
    mvc.perform(get(URL).param("q", "a".repeat(101)).with(as("ADMIN")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("q"))
        .andExpect(jsonPath("$.errors[0].code").value("SIZE"));
  }

  @Test
  void deepPageIsRejectedWithWindowCode() throws Exception {
    mvc.perform(get(URL).param("page", "201").param("size", "50").with(as("ADMIN")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("page"))
        .andExpect(jsonPath("$.errors[0].code").value("MAX_RESULT_WINDOW"));
  }
}
