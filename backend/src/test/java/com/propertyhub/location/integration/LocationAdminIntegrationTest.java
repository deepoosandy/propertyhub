package com.propertyhub.location.integration;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Admin toggles against MySQL; restores seed state after each test. */
@Testcontainers(disabledWithoutDocker = true)
class LocationAdminIntegrationTest extends AbstractIntegrationTest {

  @Autowired private MockMvc mvc;

  private static JwtRequestPostProcessor admin() {
    return jwt()
        .jwt(j -> j.subject("01ADMIN"))
        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
  }

  private ResultActions toggle(String path, boolean active) throws Exception {
    return mvc.perform(
        patch("/api/v1/admin/cities/" + path)
            .with(admin())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"active\":" + active + "}"));
  }

  @AfterEach
  void restore() throws Exception {
    toggle("balrampur", true);
    toggle("balrampur/localities/civil-lines", true);
  }

  @Test
  void cityToggleHidesAndRestoresPublicLookup() throws Exception {
    toggle("balrampur", false)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(false))
        .andExpect(jsonPath("$.localityCount").value(2))
        .andExpect(jsonPath("$.activeLocalityCount").value(2));
    mvc.perform(get("/api/v1/cities")).andExpect(jsonPath("$[*].slug", not(hasItem("balrampur"))));
    mvc.perform(get("/api/v1/cities/balrampur/localities")).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/admin/cities").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.slug=='balrampur')].active").value(false));

    toggle("balrampur", true).andExpect(status().isOk());
    mvc.perform(get("/api/v1/cities")).andExpect(jsonPath("$[*].slug", hasItem("balrampur")));
  }

  @Test
  void localityToggleWorksWhileCityInactive() throws Exception {
    toggle("balrampur", false).andExpect(status().isOk());
    toggle("balrampur/localities/civil-lines", false)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(false));
    mvc.perform(get("/api/v1/admin/cities/balrampur/localities").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2));

    toggle("balrampur", true).andExpect(status().isOk());
    mvc.perform(get("/api/v1/cities/balrampur/localities"))
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].slug").value("station-road"));
    toggle("balrampur/localities/nowhere", false)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LOCALITY_NOT_FOUND"));
  }
}
