package com.propertyhub.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.identity.application.AdminUserQuery;
import com.propertyhub.identity.application.AdminUserService;
import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.UserSearch;
import com.propertyhub.identity.domain.UserSearchCriteria;
import com.propertyhub.identity.domain.VerificationStatus;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** T-020 GET /admin/users against MySQL: filters, ordering, paging, indexes, statement count. */
@Testcontainers(disabledWithoutDocker = true)
class AdminUserSearchIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_811_100_000L);
  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private NamedParameterJdbcTemplate named;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private EntityManagerFactory emf;
  @Autowired private AdminUserService service;

  private record U(long id, String publicId, String phone) {}

  /** Unique letters-only name token so each test only sees its own rows. */
  private String token;

  private long cityId;
  private String citySlug;
  private U staff;
  private String staffBearer;

  @BeforeEach
  void setUp() {
    token = "Tok" + Ulid.generate().substring(16).replaceAll("[0-9]", "q");
    citySlug = "admintown-" + Ulid.generate().substring(18).toLowerCase();
    long stateId = jdbc.queryForObject("select min(id) from states", Long.class);
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active) values (?, ?, ?, ?, 1)",
        Ulid.generate(),
        stateId,
        "Admin Town",
        citySlug);
    cityId = jdbc.queryForObject("select id from cities where slug = ?", Long.class, citySlug);
    staff = user("Staff " + token, 0, Role.USER, Role.MODERATOR);
    staffBearer = "Bearer " + tokens.issue(staff.publicId(), List.of("MODERATOR")).value();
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
        "insert into broker_profiles (user_id, agency_name, operating_city_ids,"
            + " verification_status, verification_requested_at, created_at, updated_at)"
            + " values (?, 'Agency', ?, ?, ?, ?, ?)",
        user.id(),
        "[" + cityId + "]",
        status.name(),
        status == VerificationStatus.PENDING ? at : null,
        at,
        at);
  }

  private JsonNode get200(String query) throws Exception {
    ResultActions result =
        mvc.perform(get("/api/v1/admin/users?" + query).header("Authorization", staffBearer))
            .andExpect(status().isOk());
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private static List<String> ids(JsonNode page) {
    List<String> ids = new ArrayList<>();
    page.get("items").forEach(i -> ids.add(i.get("id").asString()));
    return ids;
  }

  @Test
  void nameFilterIsCaseInsensitiveContainsNewestFirst() throws Exception {
    U old = user("Asha " + token + " Verma", 30, Role.USER);
    U recent = user("Ravi " + token, 10, Role.USER);
    user("Somebody Else", 5, Role.USER);

    JsonNode page = get200("q=" + token.toLowerCase().substring(1));

    assertThat(ids(page)).containsExactly(staff.publicId(), recent.publicId(), old.publicId());
    assertThat(page.get("totalItems").asLong()).isEqualTo(3);
    JsonNode first = page.get("items").get(1);
    assertThat(first.get("phone").asString()).isEqualTo(recent.phone());
    assertThat(first.get("active").asBoolean()).isTrue();
    assertThat(first.get("createdAt").asString()).isNotBlank();
    assertThat(first.get("preferredCity").asString()).isEqualTo(citySlug);
  }

  private JsonNode search(String q) throws Exception {
    String body =
        mvc.perform(get("/api/v1/admin/users").param("q", q).header("Authorization", staffBearer))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(body);
  }

  @Test
  void likeWildcardsAndBackslashInNameAreLiteral() throws Exception {
    U percent = user(token + "a%b", 5, Role.USER);
    user(token + "aXb", 5, Role.USER);
    U underscore = user(token + "c_d", 5, Role.USER);
    user(token + "cZd", 5, Role.USER);
    U backslash = user(token + "e\\f", 5, Role.USER);
    user(token + "ef", 5, Role.USER);
    U bang = user(token + "g!h", 5, Role.USER);
    user(token + "gh", 5, Role.USER);

    assertThat(ids(search(token + "a%b"))).containsExactly(percent.publicId());
    assertThat(ids(search(token + "c_d"))).containsExactly(underscore.publicId());
    assertThat(ids(search(token + "e\\f"))).containsExactly(backslash.publicId());
    assertThat(ids(search(token + "g!h"))).containsExactly(bang.publicId());
  }

  @Test
  void deletedUsersAreNeverListed() throws Exception {
    U kept = user("Kept " + token, 1, Role.USER);
    U statusDeleted = user("Gone " + token, 2, Role.USER);
    U softDeleted = user("Soft " + token, 3, Role.USER);
    U blocked = user("Blocked " + token, 4, Role.USER);
    jdbc.update("update users set status = 'DELETED' where id = ?", statusDeleted.id());
    jdbc.update("update users set deleted_at = now(6) where id = ?", softDeleted.id());
    jdbc.update("update users set status = 'BLOCKED' where id = ?", blocked.id());

    JsonNode page = search(token);
    assertThat(ids(page)).containsExactly(staff.publicId(), kept.publicId(), blocked.publicId());
    assertThat(page.get("items").get(2).get("active").asBoolean()).isFalse();
    assertThat(ids(search(statusDeleted.phone()))).isEmpty();
    assertThat(ids(search(softDeleted.phone()))).isEmpty();
  }

  @Test
  void shortPhoneQueryIsRejected() throws Exception {
    mvc.perform(get("/api/v1/admin/users").param("q", "+12").header("Authorization", staffBearer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("q"));
  }

  @Test
  void editingAPendingProfileKeepsItsQueuePosition() throws Exception {
    U first = user("First " + token, 5, Role.USER);
    U second = user("Second " + token, 5, Role.USER);
    broker(first, VerificationStatus.PENDING, 60);
    broker(second, VerificationStatus.PENDING, 30);

    mvc.perform(
            put("/api/v1/me/broker-profile")
                .header(
                    "Authorization",
                    "Bearer " + tokens.issue(first.publicId(), List.of("USER")).value())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operatingCities\":[\"" + citySlug + "\"],\"bio\":\"Updated bio\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verificationStatus").value("PENDING"));

    Map<String, Object> row =
        jdbc.queryForMap(
            "select bio, verification_requested_at from broker_profiles where user_id = ?",
            first.id());
    assertThat(row.get("bio")).isEqualTo("Updated bio");
    assertThat(((java.time.LocalDateTime) row.get("verification_requested_at")))
        .isEqualTo(Timestamp.from(NOW.minus(60, ChronoUnit.MINUTES)).toLocalDateTime());
    assertThat(ids(get200("q=" + token + "&brokerVerification=PENDING")))
        .containsExactly(first.publicId(), second.publicId());
  }

  @Test
  void digitsQueryMatchesPhoneSuffix() throws Exception {
    U target = user("Phone " + token, 5, Role.USER);
    U other = user("Phone " + token, 6, Role.USER);
    String suffix = target.phone().substring(target.phone().length() - 8);

    JsonNode page = get200("q=" + suffix);

    assertThat(ids(page)).contains(target.publicId()).doesNotContain(other.publicId());
    page.get("items").forEach(i -> assertThat(i.get("phone").asString()).endsWith(suffix));
    String full =
        mvc.perform(
                get("/api/v1/admin/users")
                    .param("q", target.phone())
                    .header("Authorization", staffBearer))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(ids(json.readTree(full))).containsExactly(target.publicId());
  }

  @Test
  void roleAndBrokerVerificationFiltersCombine() throws Exception {
    U broker = user("Broker " + token, 20, Role.USER, Role.BROKER);
    U pendingUser = user("Pending " + token, 15, Role.USER);
    U verified = user("Verified " + token, 10, Role.USER, Role.BROKER);
    broker(broker, VerificationStatus.REJECTED, 20);
    broker(pendingUser, VerificationStatus.PENDING, 15);
    broker(verified, VerificationStatus.VERIFIED, 10);

    assertThat(ids(get200("q=" + token + "&role=BROKER")))
        .containsExactly(verified.publicId(), broker.publicId());
    assertThat(ids(get200("q=" + token + "&role=MODERATOR"))).containsExactly(staff.publicId());
    assertThat(ids(get200("q=" + token + "&brokerVerification=VERIFIED")))
        .containsExactly(verified.publicId());
    assertThat(ids(get200("q=" + token + "&role=BROKER&brokerVerification=REJECTED")))
        .containsExactly(broker.publicId());
    assertThat(ids(get200("q=" + token + "&role=BROKER&brokerVerification=PENDING"))).isEmpty();

    JsonNode pending = get200("q=" + token + "&brokerVerification=PENDING");
    JsonNode item = pending.get("items").get(0);
    assertThat(item.get("id").asString()).isEqualTo(pendingUser.publicId());
    assertThat(item.get("brokerProfile").get("verificationStatus").asString()).isEqualTo("PENDING");
    assertThat(item.get("brokerProfile").get("operatingCities").get(0).asString())
        .isEqualTo(citySlug);
    assertThat(item.get("roles").get(0).asString()).isEqualTo("USER");
  }

  @Test
  void pendingQueueSortsOldestSubmissionFirst() throws Exception {
    U newestUser = user("A " + token, 1, Role.USER);
    U oldestUser = user("B " + token, 100, Role.USER);
    U middle = user("C " + token, 50, Role.USER);
    broker(newestUser, VerificationStatus.PENDING, 90);
    broker(oldestUser, VerificationStatus.PENDING, 5);
    broker(middle, VerificationStatus.PENDING, 30);

    assertThat(ids(get200("q=" + token + "&brokerVerification=PENDING")))
        .containsExactly(newestUser.publicId(), middle.publicId(), oldestUser.publicId());
  }

  @Test
  void pagingSplitsTheOrderedResult() throws Exception {
    List<String> expected = new ArrayList<>(List.of(staff.publicId()));
    for (int i = 1; i <= 4; i++) {
      expected.add(user("Pager " + token, i, Role.USER).publicId());
    }
    JsonNode first = get200("q=" + token + "&size=2&page=0");
    JsonNode last = get200("q=" + token + "&size=2&page=2");

    assertThat(first.get("totalItems").asLong()).isEqualTo(5);
    assertThat(first.get("totalPages").asInt()).isEqualTo(3);
    assertThat(first.get("size").asInt()).isEqualTo(2);
    assertThat(ids(first)).containsExactlyElementsOf(expected.subList(0, 2));
    assertThat(ids(get200("q=" + token + "&size=2&page=1")))
        .containsExactlyElementsOf(expected.subList(2, 4));
    assertThat(last.get("page").asInt()).isEqualTo(2);
    assertThat(ids(last)).containsExactly(expected.get(4));
    assertThat(ids(get200("q=" + token + "&size=2&page=9"))).isEmpty();
  }

  @Test
  void plainUserAndBlockedStaffAreRejected() throws Exception {
    U plain = user("Plain " + token, 1, Role.USER);
    mvc.perform(
            get("/api/v1/admin/users")
                .header(
                    "Authorization",
                    "Bearer " + tokens.issue(plain.publicId(), List.of("USER")).value()))
        .andExpect(status().isForbidden());
    jdbc.update("update users set status = 'BLOCKED' where id = ?", staff.id());
    mvc.perform(get("/api/v1/admin/users").header("Authorization", staffBearer))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").exists());
  }

  @Test
  void statementCountDoesNotGrowWithPageSize() {
    CurrentUser caller = new CurrentUser(staff.publicId(), Set.of("MODERATOR"));
    for (int i = 1; i <= 6; i++) {
      U u = user("Many " + token, i, Role.USER, Role.BROKER);
      broker(u, VerificationStatus.PENDING, i);
    }
    Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      assertThat(service.search(caller, new AdminUserQuery(token, null, null), 0, 2).items())
          .hasSize(2);
      long forTwo = stats.getPrepareStatementCount();
      stats.clear();
      assertThat(service.search(caller, new AdminUserQuery(token, null, null), 0, 7).items())
          .hasSize(7);
      assertThat(stats.getPrepareStatementCount()).isEqualTo(forTwo);
    } finally {
      stats.setStatisticsEnabled(false);
    }
  }

  @Test
  void phoneAndPendingQueriesUseTheirIndexes() {
    for (int i = 0; i < 30; i++) {
      U u = user("Idx " + token, i, Role.USER);
      broker(u, i % 3 == 0 ? VerificationStatus.PENDING : VerificationStatus.VERIFIED, i);
    }
    // Enough rows that a full scan is no longer the cheapest plan, then fresh statistics.
    List<Object[]> bulk = new ArrayList<>();
    for (int i = 0; i < 1_000; i++) {
      Timestamp created = Timestamp.from(NOW.minus(1_000 + i, ChronoUnit.MINUTES));
      bulk.add(new Object[] {Ulid.generate(), "+91" + PHONES.incrementAndGet(), created, created});
    }
    jdbc.batchUpdate(
        "insert into users (public_id, phone, full_name, created_at, updated_at)"
            + " values (?, ?, 'Bulk', ?, ?)",
        bulk);
    jdbc.execute("analyze table users, user_roles, broker_profiles");
    assertKey(new UserSearchCriteria(null, "11100001", null, null), "u", "ix_users_phone_reversed");
    assertKey(
        new UserSearchCriteria(null, null, null, VerificationStatus.PENDING),
        "b",
        "ix_broker_profiles_status_requested");
    UserSearch.SqlQuery plain = UserSearch.toSql(new UserSearchCriteria(null, null, null, null));
    Map<String, Object> plan =
        named.queryForMap("explain " + plain.select() + " limit 20", plain.params());
  }

  private void assertKey(UserSearchCriteria criteria, String table, String index) {
    UserSearch.SqlQuery sql = UserSearch.toSql(criteria);
    List<Map<String, Object>> plan =
        named.queryForList("explain " + sql.select() + " limit 20", sql.params());
    assertThat(plan)
        .filteredOn(row -> table.equals(row.get("table")))
        .singleElement()
        .satisfies(row -> assertThat(row.get("key")).isEqualTo(index));
  }
}
