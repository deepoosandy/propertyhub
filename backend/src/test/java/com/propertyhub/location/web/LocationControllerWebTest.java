package com.propertyhub.location.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.location.application.CityView;
import com.propertyhub.location.application.LocalityView;
import com.propertyhub.location.application.LocationService;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.support.WebSecurityTestConfig;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LocationController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class LocationControllerWebTest {

  @Autowired private MockMvc mvc;
  @MockitoBean private LocationService locations;

  @Test
  void citiesArePublic() throws Exception {
    when(locations.listActiveCities())
        .thenReturn(List.of(new CityView("01CITY", "Lucknow", "lucknow", "Uttar Pradesh")));

    mvc.perform(get("/api/v1/cities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value("01CITY"))
        .andExpect(jsonPath("$[0].name").value("Lucknow"))
        .andExpect(jsonPath("$[0].slug").value("lucknow"))
        .andExpect(jsonPath("$[0].state").value("Uttar Pradesh"));
  }

  @Test
  void localitiesArePublicAndFilterable() throws Exception {
    when(locations.listLocalities("lucknow", "gom"))
        .thenReturn(List.of(new LocalityView("01LOC", "Gomti Nagar", "gomti-nagar", "226010")));

    mvc.perform(get("/api/v1/cities/lucknow/localities").param("q", "gom"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].name").value("Gomti Nagar"))
        .andExpect(jsonPath("$[0].pincode").value("226010"));
  }

  @Test
  void unknownCityIs404Problem() throws Exception {
    when(locations.listLocalities("atlantis", null))
        .thenThrow(new NotFoundException(LocationService.CITY_NOT_FOUND, "City not found"));

    mvc.perform(get("/api/v1/cities/atlantis/localities"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
  }

  @Test
  void emptyQueryIsRejected() throws Exception {
    mvc.perform(get("/api/v1/cities/lucknow/localities").param("q", ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("q"));
  }

  @Test
  void writesAreNotPublic() throws Exception {
    mvc.perform(post("/api/v1/cities")).andExpect(status().isUnauthorized());
  }

  @Test
  void unknownPathIsNotFoundProblemForAuthenticatedCallers() throws Exception {
    mvc.perform(
            get("/api/v1/nothing-here")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.jwt()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }
}
