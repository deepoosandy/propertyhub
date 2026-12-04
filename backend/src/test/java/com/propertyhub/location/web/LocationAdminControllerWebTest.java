package com.propertyhub.location.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.location.application.AdminCityView;
import com.propertyhub.location.application.AdminLocalityView;
import com.propertyhub.location.application.LocationAdminService;
import com.propertyhub.location.application.LocationService;
import com.propertyhub.shared.web.NotFoundException;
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
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LocationAdminController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class LocationAdminControllerWebTest {

  private static final AdminCityView CITY =
      new AdminCityView("01CITY", "Lucknow", "lucknow", "Uttar Pradesh", false, 6, 5);

  @Autowired private MockMvc mvc;
  @MockitoBean private LocationAdminService admin;

  private static JwtRequestPostProcessor as(String role) {
    return jwt()
        .jwt(j -> j.subject("01USER"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  @Test
  void anonymousIsUnauthorized() throws Exception {
    mvc.perform(get("/api/v1/admin/cities")).andExpect(status().isUnauthorized());
    mvc.perform(
            patch("/api/v1/admin/cities/lucknow")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}"))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(admin);
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER", "BROKER", "MODERATOR"})
  void nonAdminsAreForbidden(String role) throws Exception {
    mvc.perform(get("/api/v1/admin/cities").with(as(role)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mvc.perform(get("/api/v1/admin/cities/lucknow/localities").with(as(role)))
        .andExpect(status().isForbidden());
    mvc.perform(
            patch("/api/v1/admin/cities/lucknow/localities/gomti-nagar")
                .with(as(role))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(admin);
  }

  @Test
  void adminListsCities() throws Exception {
    when(admin.listCities(any())).thenReturn(List.of(CITY));

    mvc.perform(get("/api/v1/admin/cities").with(as("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value("01CITY"))
        .andExpect(jsonPath("$[0].state").value("Uttar Pradesh"))
        .andExpect(jsonPath("$[0].active").value(false))
        .andExpect(jsonPath("$[0].localityCount").value(6))
        .andExpect(jsonPath("$[0].activeLocalityCount").value(5));
  }

  @Test
  void adminTogglesCity() throws Exception {
    when(admin.setCityActive(any(), eq("lucknow"), eq(false))).thenReturn(CITY);

    mvc.perform(
            patch("/api/v1/admin/cities/lucknow")
                .with(as("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.slug").value("lucknow"))
        .andExpect(jsonPath("$.active").value(false));
  }

  @Test
  void adminListsAndTogglesLocalities() throws Exception {
    AdminLocalityView loc =
        new AdminLocalityView("01LOC", "Gomti Nagar", "gomti-nagar", "226010", true);
    when(admin.listLocalities(any(), eq("lucknow"))).thenReturn(List.of(loc));
    when(admin.setLocalityActive(any(), eq("lucknow"), eq("gomti-nagar"), eq(true)))
        .thenReturn(loc);

    mvc.perform(get("/api/v1/admin/cities/lucknow/localities").with(as("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].pincode").value("226010"))
        .andExpect(jsonPath("$[0].active").value(true));
    mvc.perform(
            patch("/api/v1/admin/cities/lucknow/localities/gomti-nagar")
                .with(as("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.slug").value("gomti-nagar"));
  }

  @Test
  void unknownCityAndLocalityAre404() throws Exception {
    when(admin.listLocalities(any(), eq("atlantis")))
        .thenThrow(new NotFoundException(LocationService.CITY_NOT_FOUND, "City not found"));
    when(admin.setLocalityActive(any(), eq("lucknow"), eq("nowhere"), eq(false)))
        .thenThrow(
            new NotFoundException(LocationAdminService.LOCALITY_NOT_FOUND, "Locality not found"));

    mvc.perform(get("/api/v1/admin/cities/atlantis/localities").with(as("ADMIN")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
    mvc.perform(
            patch("/api/v1/admin/cities/lucknow/localities/nowhere")
                .with(as("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LOCALITY_NOT_FOUND"));
  }

  @Test
  void missingActiveIsValidationError() throws Exception {
    mvc.perform(
            patch("/api/v1/admin/cities/lucknow")
                .with(as("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("active"));
    verifyNoInteractions(admin);
  }
}
