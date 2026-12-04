package com.propertyhub.identity.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.application.BrokerProfileCommand;
import com.propertyhub.identity.application.BrokerProfileView;
import com.propertyhub.identity.application.ProfileService;
import com.propertyhub.identity.application.UserProfileView;
import com.propertyhub.support.WebSecurityTestConfig;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MeController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class MeControllerWebTest {

  private static final UserProfileView PROFILE =
      new UserProfileView(
          "01USER",
          "Asha",
          "+919876541234",
          null,
          List.of("USER"),
          "lucknow",
          "hi",
          null,
          new BrokerProfileView(
              "Awadh Realty", null, null, List.of("lucknow"), 5, null, "PENDING"));

  @Autowired private MockMvc mvc;
  @MockitoBean private ProfileService profiles;

  @Test
  void anonymousIsUnauthorizedProblem() throws Exception {
    mvc.perform(get("/api/v1/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("WWW-Authenticate", "Bearer"))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.requestId").exists());
    mvc.perform(patch("/api/v1/me").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            put("/api/v1/me/broker-profile")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operatingCities\":[\"lucknow\"]}"))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(profiles);
  }

  @Test
  void invalidBearerTokenIsRejected() throws Exception {
    mvc.perform(get("/api/v1/me").header("Authorization", "Bearer not-a-jwt"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("ACCESS_TOKEN_INVALID"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER", "BROKER", "MODERATOR", "ADMIN"})
  void anyAuthenticatedRoleReadsOwnProfile(String role) throws Exception {
    when(profiles.getProfile("01USER")).thenReturn(PROFILE);

    mvc.perform(
            get("/api/v1/me")
                .with(
                    jwt()
                        .jwt(j -> j.subject("01USER"))
                        .authorities(new SimpleGrantedAuthority("ROLE_" + role))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("01USER"))
        .andExpect(jsonPath("$.preferredCity").value("lucknow"))
        .andExpect(jsonPath("$.email").doesNotExist())
        .andExpect(jsonPath("$.brokerProfile.operatingCities[0]").value("lucknow"))
        .andExpect(jsonPath("$.brokerProfile.verificationStatus").value("PENDING"));
  }

  @Test
  void patchValidatesLanguageAndEmail() throws Exception {
    mvc.perform(
            patch("/api/v1/me")
                .with(jwt().jwt(j -> j.subject("01USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"preferredLanguage\":\"fr\",\"email\":\"nope\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.length()").value(2));
    verifyNoInteractions(profiles);
  }

  @Test
  void patchUpdatesOwnProfile() throws Exception {
    when(profiles.updateProfile(eq("01USER"), any())).thenReturn(PROFILE);

    mvc.perform(
            patch("/api/v1/me")
                .with(jwt().jwt(j -> j.subject("01USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Asha\",\"preferredLanguage\":\"hi\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fullName").value("Asha"));
  }

  @Test
  void brokerProfileNeedsAtLeastOneCity() throws Exception {
    mvc.perform(
            put("/api/v1/me/broker-profile")
                .with(jwt().jwt(j -> j.subject("01USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operatingCities\":[],\"yearsExperience\":-1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.length()").value(2));
    verifyNoInteractions(profiles);
  }

  @Test
  void brokerProfileIsSavedForTheCaller() throws Exception {
    when(profiles.saveBrokerProfile(eq("01USER"), any())).thenReturn(PROFILE.brokerProfile());

    mvc.perform(
            put("/api/v1/me/broker-profile")
                .with(jwt().jwt(j -> j.subject("01USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"agencyName\":\"Awadh Realty\",\"operatingCities\":[\"lucknow\"],"
                        + "\"yearsExperience\":5}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.agencyName").value("Awadh Realty"))
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
    verify(profiles)
        .saveBrokerProfile(
            "01USER",
            new BrokerProfileCommand("Awadh Realty", null, null, List.of("lucknow"), 5, null));
  }
}
