package com.propertyhub.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.VerificationStatus;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** QA (T-020): GET /admin/users edge cases and contract shape against MySQL. */
@Testcontainers(disabledWithoutDocker = true)
class AdminUsersVerificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_822_200_000L);
  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;

  private record U(long id, String publicId, String phone) {}

  private String token;
  private long cityId;
  private String citySlug;
  private U staff;
  private String staffBearer;

  @BeforeEach
  void setUp() {
    token = "Qa" + Ulid.generate().substring(16).replaceAll("[0-9]", "z");
    citySlug = "qatown-" + Ulid.generate().substring(18).toLowerCase();
    long stateId = jdbc.queryForObject("select min(id) from states", Long.class);
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active) values (?, ?, ?, ?, 1)",
        Ulid.generate(),
        stateId,
        "QA Town",
        citySlug);
    cityId = jdbc.queryForObject("select id from cities where slug = ?", Long.class, citySlug);
    staff = user("Staff " + token, 0, Role.USER, Role.ADMIN);
    staffBearer = "Bearer " + tokens.issue(staff.publicId(), List.of("ADMIN")).value();
  }

  private U user(String name, int minutesAgo, Role... roles) {
    String publicId = Ulid.generate();
    String phone = "+91" + PHONES.incrementAndGet();
    Timestamp created = Timestamp.from(NOW.minus(minutesAgo, ChronoUnit.MINUTES));
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, preferred_city_id,"
            + " created_at, updated_at) values (?, ?, now(6), ?, ?, ?, ?)",
        publicId,
        phone,
        name,
        cityId,
        created,
        created);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    for (Role role : roles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role.name());
    }
    return new U(id, publicId, phone);
  }

  private void broker(U user, VerificationStatus status, int submittedMinutesAgo) {
    Timestamp at = Timestamp.from(NOW.minus(submittedMinutesAgo, ChronoUnit.MINUTES));
    jdbc.update(
        "insert into broker_profiles (user_id, agency_name, rera_number, office_address,"
            + " years_experience, bio, operating_city_ids, verification_status,"
            + " verification_requested_at, created_at, updated_at)"
            + " values (?, 'QA Agency', 'UPRERA1', 'Hazratganj', 7, 'Bio', ?, ?, ?, ?, ?)",
        user.id(),
        "[" + cityId + "]",
        status.name(),
        status == VerificationStatus.PENDING ? at : null,
        at,
        at);
  }

  private JsonNode search(String... params) throws Exception {
    var req = get("/api/v1/admin/users").header("Authorization", staffBearer);
    for (int i = 0; i < params.length; i += 2) {
      req.param(params[i], params[i + 1]);
    }
    return json.readTree(
        mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  }

  private void expect400(String name, String value, String field) throws Exception {
    mvc.perform(get("/api/v1/admin/users").param(name, value).header("Authorization", staffBearer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value(field));
  }

  private static List<String> ids(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.get("items").forEach(i -> ids.add(i.get("id").asString()));
    return ids;
  }

  @Test
  void deletedBrokersNeverAppearInAnyFilterAndBlockedAreInactive() throws Exception {
    U softDeleted = user("Soft " + token, 1, Role.USER, Role.BROKER);
    U statusDeleted = user("Gone " + token, 2, Role.USER, Role.BROKER);
    U blocked = user("Blocked " + token, 3, Role.USER, Role.BROKER);
    broker(softDeleted, VerificationStatus.PENDING, 10);
    broker(statusDeleted, VerificationStatus.PENDING, 20);
    broker(blocked, VerificationStatus.PENDING, 30);
    jdbc.update("update users set deleted_at = now(6) where id = ?", softDeleted.id());
    jdbc.update("update users set status = 'DELETED' where id = ?", statusDeleted.id());
    jdbc.update("update users set status = 'BLOCKED' where id = ?", blocked.id());

    JsonNode queue = search("q", token, "brokerVerification", "PENDING");
    assertThat(ids(queue)).containsExactly(blocked.publicId());
    assertThat(queue.get("totalItems").asLong()).isEqualTo(1);
    assertThat(queue.get("items").get(0).get("active").asBoolean()).isFalse();
    assertThat(ids(search("q", token, "role", "BROKER"))).containsExactly(blocked.publicId());
    assertThat(ids(search("q", softDeleted.phone().substring(3)))).isEmpty();
  }

  @Test
  void bangAndWildcardsInNameAreLiteral() throws Exception {
    U bangs = user(token + "!!x", 1, Role.USER);
    user(token + "!x", 1, Role.USER);
    U bangPercent = user(token + "!%y", 1, Role.USER);
    user(token + "!zy", 1, Role.USER);
    U bangUnderscore = user(token + "!_w", 1, Role.USER);
    user(token + "!aw", 1, Role.USER);

    assertThat(ids(search("q", token + "!!x"))).containsExactly(bangs.publicId());
    assertThat(ids(search("q", token + "!%y"))).containsExactly(bangPercent.publicId());
    assertThat(ids(search("q", token + "!_w"))).containsExactly(bangUnderscore.publicId());
    assertThat(ids(search("q", "!!!"))).isEmpty();
  }

  @Test
  void phoneSuffixAcceptsALeadingPlus() throws Exception {
    U target = user("Phone " + token, 1, Role.USER);
    String last5 = target.phone().substring(target.phone().length() - 5);

    assertThat(ids(search("q", "+" + last5))).contains(target.publicId());
    assertThat(ids(search("q", last5))).contains(target.publicId());
    assertThat(ids(search("q", target.phone()))).containsExactly(target.publicId());
    // Middle digits are not a suffix.
    String middle = target.phone().substring(5, 10);
    assertThat(ids(search("q", middle))).doesNotContain(target.publicId());
  }

  @Test
  void invalidQueriesAre400() throws Exception {
    expect400("q", "12", "q");
    expect400("q", "+12", "q");
    expect400("q", "  ab  ", "q");
    expect400("q", "a".repeat(101), "q");
    expect400("size", "51", "size");
    expect400("size", "0", "size");
    expect400("page", "-1", "page");
    expect400("role", "SUPERUSER", "role");
    expect400("brokerVerification", "MAYBE", "brokerVerification");
    mvc.perform(
            get("/api/v1/admin/users")
                .param("page", "201")
                .param("size", "50")
                .header("Authorization", staffBearer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("page"))
        .andExpect(jsonPath("$.errors[0].code").value("MAX_RESULT_WINDOW"));
  }

  @Test
  void anonymousIs401() throws Exception {
    mvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
  }

  @Test
  void rejectedBrokerReRequestingMovesToTheBackOfTheQueue() throws Exception {
    U early = user("Early " + token, 5, Role.USER, Role.BROKER);
    U later = user("Later " + token, 5, Role.USER, Role.BROKER);
    broker(early, VerificationStatus.PENDING, 120);
    broker(later, VerificationStatus.PENDING, 30);
    // The app writes UTC (Hibernate); stamp the fixture in UTC too so the queue order compares.
    jdbc.update(
        "update broker_profiles set verification_requested_at = utc_timestamp(6) - interval 120"
            + " minute where user_id = ?",
        early.id());
    jdbc.update(
        "update broker_profiles set verification_requested_at = utc_timestamp(6) - interval 30"
            + " minute where user_id = ?",
        later.id());
    LocalDateTime before =
        jdbc.queryForObject(
            "select verification_requested_at from broker_profiles where user_id = ?",
            LocalDateTime.class,
            early.id());
    assertThat(ids(search("q", token, "brokerVerification", "PENDING")))
        .containsExactly(early.publicId(), later.publicId());

    mvc.perform(
            post("/api/v1/admin/brokers/" + early.publicId() + "/verification")
                .header("Authorization", staffBearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"REJECT\",\"reasonCode\":\"RERA not found\"}"))
        .andExpect(status().isOk());
    assertThat(ids(search("q", token, "brokerVerification", "PENDING")))
        .containsExactly(later.publicId());
    assertThat(ids(search("q", token, "brokerVerification", "REJECTED")))
        .containsExactly(early.publicId());

    mvc.perform(
            put("/api/v1/me/broker-profile")
                .header(
                    "Authorization",
                    "Bearer " + tokens.issue(early.publicId(), List.of("USER", "BROKER")).value())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operatingCities\":[\"" + citySlug + "\"],\"reraNumber\":\"UPRERA2\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));

    LocalDateTime requestedAt =
        jdbc.queryForObject(
            "select verification_requested_at from broker_profiles where user_id = ?",
            LocalDateTime.class,
            early.id());
    assertThat(requestedAt).isAfter(before.plusMinutes(100));
    assertThat(ids(search("q", token, "brokerVerification", "PENDING")))
        .containsExactly(later.publicId(), early.publicId());
  }

  @Test
  void responseMatchesTheAdminUserPageContract() throws Exception {
    U b = user("Shape " + token, 1, Role.USER, Role.BROKER);
    broker(b, VerificationStatus.VERIFIED, 1);
    JsonNode page = search("q", "Shape " + token);

    Set<String> top = new HashSet<>();
    page.propertyNames().forEach(top::add);
    assertThat(top).containsExactlyInAnyOrder("page", "size", "totalItems", "totalPages", "items");
    assertThat(page.get("page").isIntegralNumber()).isTrue();
    assertThat(page.get("size").isIntegralNumber()).isTrue();
    assertThat(page.get("totalItems").isIntegralNumber()).isTrue();
    assertThat(page.get("totalPages").isIntegralNumber()).isTrue();
    assertThat(page.get("items").isArray()).isTrue();

    JsonNode item = page.get("items").get(0);
    Set<String> allowed =
        Set.of(
            "id",
            "fullName",
            "phone",
            "email",
            "roles",
            "preferredCity",
            "preferredLanguage",
            "avatarUrl",
            "brokerProfile",
            "active",
            "createdAt");
    item.propertyNames().forEach(n -> assertThat(allowed).as("AdminUser field " + n).contains(n));
    assertThat(item.get("id").asString()).isEqualTo(b.publicId());
    assertThat(item.get("fullName").asString()).isEqualTo("Shape " + token);
    assertThat(item.get("phone").asString()).isEqualTo(b.phone());
    assertThat(item.get("roles").isArray()).isTrue();
    List<String> roles = new ArrayList<>();
    item.get("roles").forEach(r -> roles.add(r.asString()));
    assertThat(roles).containsExactlyInAnyOrder("USER", "BROKER");
    assertThat(item.get("preferredCity").asString()).isEqualTo(citySlug);
    assertThat(item.get("active").isBoolean()).isTrue();
    OffsetDateTime.parse(item.get("createdAt").asString()); // RFC 3339 date-time

    JsonNode bp = item.get("brokerProfile");
    Set<String> bpAllowed =
        Set.of(
            "agencyName",
            "reraNumber",
            "officeAddress",
            "operatingCities",
            "yearsExperience",
            "bio",
            "verificationStatus");
    bp.propertyNames()
        .forEach(n -> assertThat(bpAllowed).as("BrokerProfile field " + n).contains(n));
    assertThat(bp.get("agencyName").asString()).isEqualTo("QA Agency");
    assertThat(bp.get("operatingCities").isArray()).isTrue();
    assertThat(bp.get("operatingCities").get(0).asString()).isEqualTo(citySlug);
    assertThat(bp.get("yearsExperience").isIntegralNumber()).isTrue();
    assertThat(bp.get("verificationStatus").asString()).isEqualTo("VERIFIED");
  }
}
