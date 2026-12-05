package com.propertyhub.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.domain.Role;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * REQ-003 r9: saving a broker profile makes the account a BROKER (PENDING); posting waits for the
 * admin's decision; a rejected applicant goes back to being an owner and may re-apply.
 */
@Testcontainers(disabledWithoutDocker = true)
class BrokerRoleIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_988_800_000L);
  private static final String LISTING =
      """
      {"transactionType":"SALE","propertyType":"APARTMENT","title":"Broker role test flat",
       "citySlug":"lucknow","localitySlug":"gomti-nagar","price":4500000,
       "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
      """;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;

  private record U(long id, String publicId, String bearer) {}

  private U applicant;
  private U admin;

  @BeforeEach
  void setUp() {
    applicant = user(List.of(Role.USER));
    admin = user(List.of(Role.USER, Role.ADMIN));
  }

  private U user(List<Role> roles) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at,"
            + " updated_at) values (?, ?, now(6), 'Role Test', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    for (Role role : roles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role.name());
    }
    String bearer =
        "Bearer " + tokens.issue(publicId, roles.stream().map(Role::name).toList()).value();
    return new U(id, publicId, bearer);
  }

  private List<String> roles(U user) {
    return jdbc.queryForList(
        "select role from user_roles where user_id = ? order by role", String.class, user.id());
  }

  private ResultActions saveBrokerProfile() throws Exception {
    return mvc.perform(
        put("/api/v1/me/broker-profile")
            .header("Authorization", applicant.bearer())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"agencyName\":\"Role Realty\",\"operatingCities\":[\"lucknow\"]}"));
  }

  private ResultActions createListing() throws Exception {
    return mvc.perform(
        post("/api/v1/properties")
            .header("Authorization", applicant.bearer())
            .contentType(MediaType.APPLICATION_JSON)
            .content(LISTING));
  }

  private ResultActions decide(String body) throws Exception {
    return mvc.perform(
        post("/api/v1/admin/brokers/" + applicant.publicId() + "/verification")
            .header("Authorization", admin.bearer())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  @Test
  void pendingBrokerWaitsRejectedGoesBackToOwnerAndCanReApply() throws Exception {
    createListing().andExpect(status().isCreated()); // a plain user posts as an owner

    saveBrokerProfile().andExpect(status().isOk());
    saveBrokerProfile().andExpect(status().isOk()); // re-saving is idempotent
    assertThat(roles(applicant)).containsExactly("BROKER", "USER");

    // pending: posting waits for the admin's decision (REQ-002 r2)
    createListing()
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));

    // rejected: back to a normal user who can post as an owner again
    decide("{\"action\":\"REJECT\",\"reasonCode\":\"RERA not found\"}").andExpect(status().isOk());
    assertThat(roles(applicant)).containsExactly("USER");
    createListing()
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.posterType").value("OWNER"));

    // re-applying makes them a pending broker again; verifying unlocks posting as a broker
    saveBrokerProfile()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));
    assertThat(roles(applicant)).containsExactly("BROKER", "USER");
    decide("{\"action\":\"VERIFY\"}").andExpect(status().isOk());
    assertThat(roles(applicant)).containsExactly("BROKER", "USER");
    createListing()
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.posterType").value("BROKER"));
  }
}
