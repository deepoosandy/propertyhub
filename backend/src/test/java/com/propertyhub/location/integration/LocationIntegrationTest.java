package com.propertyhub.location.integration;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Seed data (R__location_seed.sql) is served from MySQL. */
@Testcontainers(disabledWithoutDocker = true)
class LocationIntegrationTest extends AbstractIntegrationTest {

  @Autowired private MockMvc mvc;

  @Test
  void launchCitiesAreSeeded() throws Exception {
    mvc.perform(get("/api/v1/cities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].slug", hasItems("lucknow", "balrampur")))
        .andExpect(jsonPath("$[0].state").value("Uttar Pradesh"));
  }

  @Test
  void localityPrefixSearchIsCaseInsensitive() throws Exception {
    mvc.perform(get("/api/v1/cities/lucknow/localities").param("q", "gom"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].slug").value("gomti-nagar"))
        .andExpect(jsonPath("$[0].pincode").value("226010"));
    mvc.perform(get("/api/v1/cities/balrampur/localities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2));
    mvc.perform(get("/api/v1/cities/atlantis/localities"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
  }
}
