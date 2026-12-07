package com.propertyhub.listing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.listing.application.PropertySearchService;
import com.propertyhub.listing.application.SearchQuery;
import com.propertyhub.listing.domain.MysqlPropertySearch;
import com.propertyhub.listing.domain.MysqlPropertySearch.SqlQuery;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.SearchCriteria;
import com.propertyhub.listing.domain.SearchSort;
import com.propertyhub.listing.domain.TransactionType;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** T-009 against MySQL: search filters, sorting, paging, FULLTEXT, shortlist and plans. */
@Testcontainers(disabledWithoutDocker = true)
class SearchAndShortlistIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_866_600_000L);
  private static final AtomicInteger CITIES = new AtomicInteger();
  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private NamedParameterJdbcTemplate named;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private EntityManagerFactory emf;
  @Autowired private PropertySearchService searchService;

  private record Caller(long id, String publicId, String bearer) {}

  private record City(long id, String slug) {}

  private Caller user() {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Test User', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(id, publicId, "Bearer " + tokens.issue(publicId, List.of("USER")).value());
  }

  private City city(boolean active) {
    String slug = "searchtown-" + CITIES.incrementAndGet() + "-" + Ulid.generate().substring(20);
    long stateId = jdbc.queryForObject("select min(id) from states", Long.class);
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active) values (?, ?, ?, ?, ?)",
        Ulid.generate(),
        stateId,
        "Search Town",
        slug.toLowerCase(),
        active);
    return new City(
        jdbc.queryForObject("select id from cities where slug = ?", Long.class, slug.toLowerCase()),
        slug.toLowerCase());
  }

  private long locality(City city, String slug) {
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug) values (?, ?, ?, ?)",
        Ulid.generate(),
        city.id(),
        slug,
        slug);
    return jdbc.queryForObject(
        "select id from localities where city_id = ? and slug = ?", Long.class, city.id(), slug);
  }

  /** Listing row written directly (search only reads columns), published {@code daysAgo}. */
  private record L(
      String status,
      String transaction,
      String type,
      long price,
      Integer bedrooms,
      int sqft,
      String furnishing,
      String poster,
      String title,
      String description,
      Long localityId,
      int daysAgo) {}

  private String insert(Caller owner, City city, L l) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into properties (public_id, slug, posted_by_user_id, poster_type, transaction_type,"
            + " property_type, status, title, description, city_id, locality_id, price, area_value,"
            + " area_unit, area_sqft, bedrooms, furnishing, published_at)"
            + " values (?, 'slug', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SQFT', ?, ?, ?, ?)",
        publicId,
        owner.id(),
        l.poster(),
        l.transaction(),
        l.type(),
        l.status(),
        l.title(),
        l.description(),
        city.id(),
        l.localityId(),
        l.price(),
        l.sqft(),
        l.sqft(),
        l.bedrooms(),
        l.furnishing(),
        Timestamp.from(NOW.minus(l.daysAgo(), ChronoUnit.DAYS)));
    return publicId;
  }

  private ResultActions call(MockHttpServletRequestBuilder request, Caller c) throws Exception {
    if (c != null) {
      request.header("Authorization", c.bearer());
    }
    return mvc.perform(request);
  }

  private JsonNode search(City city, String params, Caller c) throws Exception {
    String body =
        call(get("/api/v1/properties?city=" + city.slug() + params), c)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(body);
  }

  private List<String> ids(City city, String params) throws Exception {
    List<String> ids = new ArrayList<>();
    search(city, params, null).get("items").forEach(i -> ids.add(i.get("id").asText()));
    return ids;
  }

  /** A city with four visible listings and hidden ones around it. */
  private final class Market {
    final Caller owner = user();
    final City city = city(true);
    final long a = locality(city, "alpha");
    final long b = locality(city, "beta");
    final String l1 =
        insert(
            owner,
            city,
            new L(
                "ACTIVE",
                "SALE",
                "APARTMENT",
                5_000_000,
                2,
                1000,
                "FURNISHED",
                "OWNER",
                "Corner flat near park",
                "Bright rooms",
                a,
                1));
    final String l2 =
        insert(
            owner,
            city,
            new L(
                "ACTIVE",
                "RENT",
                "APARTMENT",
                20_000,
                3,
                1500,
                "UNFURNISHED",
                "BROKER",
                "Family apartment for rent",
                "Close to school",
                b,
                2));
    final String l3 =
        insert(
            owner,
            city,
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                12_000_000,
                4,
                3000,
                "SEMI_FURNISHED",
                "BROKER",
                "Luxury villa with garden",
                "Private garden and pool",
                b,
                3));
    final String l4 =
        insert(
            owner,
            city,
            new L(
                "ACTIVE",
                "SALE",
                "PLOT",
                3_000_000,
                null,
                2000,
                null,
                "OWNER",
                "Residential plot east facing",
                "Corner plot, wide corner road",
                a,
                4));
    final String paused = hidden("PAUSED");
    final String pending = hidden("PENDING_REVIEW");
    final String sold = hidden("SOLD");
    final String deleted = hidden("ACTIVE");

    Market() {
      jdbc.update("update properties set deleted_at = now(6) where public_id = ?", deleted);
      // same data in another city never leaks in
      insert(
          owner,
          city(true),
          new L(
              "ACTIVE",
              "SALE",
              "APARTMENT",
              5_000_000,
              2,
              1000,
              "FURNISHED",
              "OWNER",
              "Corner flat near park",
              "Bright rooms",
              null,
              1));
    }

    private String hidden(String status) {
      return insert(
          owner,
          city,
          new L(
              status,
              "SALE",
              "APARTMENT",
              5_000_000,
              2,
              1000,
              "FURNISHED",
              "OWNER",
              "Corner flat hidden",
              "Corner",
              a,
              0));
    }
  }

  @Test
  void eachFilterAloneAndCombined() throws Exception {
    Market m = new Market();
    City c = m.city;
    assertThat(ids(c, "")).containsExactly(m.l1, m.l2, m.l3, m.l4);
    assertThat(ids(c, "&localities=alpha")).containsExactly(m.l1, m.l4);
    assertThat(ids(c, "&localities=alpha,nowhere")).containsExactly(m.l1, m.l4);
    assertThat(ids(c, "&localities=nowhere")).isEmpty();
    assertThat(ids(c, "&transactionType=RENT")).containsExactly(m.l2);
    assertThat(ids(c, "&propertyTypes=VILLA,PLOT")).containsExactly(m.l3, m.l4);
    assertThat(ids(c, "&minPrice=3000000")).containsExactly(m.l1, m.l3, m.l4);
    assertThat(ids(c, "&maxPrice=3000000")).containsExactly(m.l2, m.l4);
    assertThat(ids(c, "&bedrooms=2,4")).containsExactly(m.l1, m.l3);
    assertThat(ids(c, "&minAreaSqft=1500")).containsExactly(m.l2, m.l3, m.l4);
    assertThat(ids(c, "&maxAreaSqft=1500")).containsExactly(m.l1, m.l2);
    assertThat(ids(c, "&furnishing=FURNISHED")).containsExactly(m.l1);
    assertThat(ids(c, "&posterType=BROKER")).containsExactly(m.l2, m.l3);
    // FULLTEXT: by title word, by description word, operators are stripped
    assertThat(ids(c, "&q=garden")).containsExactly(m.l3);
    assertThat(ids(c, "&q=corner")).containsExactlyInAnyOrder(m.l1, m.l4);
    List<String> withOperators = new ArrayList<>();
    json.readTree(
            mvc.perform(
                    get("/api/v1/properties").param("city", c.slug()).param("q", "+corner -flat*"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString())
        .get("items")
        .forEach(i -> withOperators.add(i.get("id").asText()));
    assertThat(withOperators).containsExactlyInAnyOrder(m.l1, m.l4);
    assertThat(ids(c, "&q=school&sort=NEWEST")).containsExactly(m.l2);
    assertThat(ids(c, "&q=submarine")).isEmpty();
    assertThat(
            ids(
                c,
                "&transactionType=SALE&propertyTypes=APARTMENT,PLOT&localities=alpha"
                    + "&minPrice=1000000&maxPrice=6000000&minAreaSqft=900&q=corner&sort=PRICE_ASC"))
        .containsExactly(m.l4, m.l1);
    assertThat(ids(c, "&bedrooms=2&furnishing=FURNISHED&posterType=BROKER")).isEmpty();

    JsonNode page = search(c, "&size=2", null);
    assertThat(page.get("totalItems").asInt()).isEqualTo(4);
    assertThat(page.get("totalPages").asInt()).isEqualTo(2);
    JsonNode first = page.get("items").get(0);
    assertThat(first.get("city").get("slug").asText()).isEqualTo(c.slug());
    assertThat(first.get("locality").get("slug").asText()).isEqualTo("alpha");
    assertThat(first.has("isShortlisted")).isFalse();

    call(get("/api/v1/properties?city=" + c.slug() + "&minPrice=10&maxPrice=5"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
  }

  @Test
  void sortOrdersAndStablePaging() throws Exception {
    Market m = new Market();
    City c = m.city;
    assertThat(ids(c, "&sort=NEWEST")).containsExactly(m.l1, m.l2, m.l3, m.l4);
    assertThat(ids(c, "&sort=RELEVANCE")).containsExactly(m.l1, m.l2, m.l3, m.l4);
    assertThat(ids(c, "&sort=PRICE_ASC")).containsExactly(m.l2, m.l4, m.l1, m.l3);
    assertThat(ids(c, "&sort=PRICE_DESC")).containsExactly(m.l3, m.l1, m.l4, m.l2);
    // "corner" twice in l4's description outranks once in l1's title
    assertThat(ids(c, "&q=corner&sort=RELEVANCE")).containsExactly(m.l4, m.l1);

    // ties on price and published date: id breaks them, pages never overlap
    for (int i = 0; i < 5; i++) {
      insert(
          m.owner,
          c,
          new L(
              "ACTIVE",
              "SALE",
              "APARTMENT",
              5_000_000,
              2,
              1000,
              null,
              "OWNER",
              "Twin flat " + i,
              null,
              null,
              1));
    }
    List<String> all = ids(c, "&sort=PRICE_ASC&size=50");
    assertThat(all).hasSize(9);
    List<String> paged = new ArrayList<>();
    for (int p = 0; p < 5; p++) {
      paged.addAll(ids(c, "&sort=PRICE_ASC&size=2&page=" + p));
    }
    assertThat(paged).isEqualTo(all);
    assertThat(new HashSet<>(paged)).hasSize(9);
  }

  @Test
  void inactiveLocalityHiddenFromSearchButKeptInShortlist() throws Exception {
    Market m = new Market();
    Caller a = user();
    call(put("/api/v1/me/shortlist/" + m.l1), a).andExpect(status().isNoContent());
    String noLocality =
        insert(
            m.owner,
            m.city,
            new L(
                "ACTIVE",
                "SALE",
                "PLOT",
                900_000,
                null,
                800,
                null,
                "OWNER",
                "Plot without locality",
                null,
                null,
                5));
    jdbc.update("update localities set is_active = false where id = ?", m.a);

    assertThat(ids(m.city, "")).containsExactly(m.l2, m.l3, noLocality);
    assertThat(ids(m.city, "&q=corner")).isEmpty();
    assertThat(ids(m.city, "&localities=alpha")).isEmpty();
    assertThat(ids(m.city, "&localities=alpha,beta")).containsExactly(m.l2, m.l3);
    call(get("/api/v1/me/shortlist"), a)
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].id").value(m.l1))
        .andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
        .andExpect(jsonPath("$.items[0].locality.slug").value("alpha"));
  }

  @Test
  void deepPagesAreRejected() throws Exception {
    City c = city(true);
    call(get("/api/v1/properties?city=" + c.slug() + "&page=500&size=20"), null)
        .andExpect(status().isOk());
    call(get("/api/v1/properties?city=" + c.slug() + "&page=501&size=20"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].code").value("MAX_RESULT_WINDOW"));
  }

  @Test
  void unknownOrInactiveCityIs404() throws Exception {
    City inactive = city(false);
    insert(
        user(),
        inactive,
        new L(
            "ACTIVE",
            "SALE",
            "PLOT",
            1_000_000,
            null,
            1000,
            null,
            "OWNER",
            "Plot in a closed town",
            null,
            null,
            1));
    call(get("/api/v1/properties?city=" + inactive.slug()), null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
    call(get("/api/v1/properties?city=atlantis-nowhere"), null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
  }

  @Test
  void shortlistAddListRemoveAndIsShortlistedPerUser() throws Exception {
    Market m = new Market();
    Caller a = user();
    Caller b = user();
    String base = "/api/v1/me/shortlist/";
    call(put(base + m.l1), a).andExpect(status().isNoContent());
    call(put(base + m.l1), a).andExpect(status().isNoContent());
    call(put(base + m.l2), a).andExpect(status().isNoContent());
    for (String hidden : List.of(m.paused, m.pending, m.sold, m.deleted, Ulid.generate())) {
      call(put(base + hidden), a)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    }
    // DB and JVM clocks may differ: move l1 back relative to its own stored time
    jdbc.update(
        "update shortlists set created_at = created_at - interval 1 hour where user_id = ?"
            + " and property_id = (select id from properties where public_id = ?)",
        a.id(),
        m.l1);

    // isShortlisted per caller in search, details, my listings
    Map<String, Boolean> forA = flags(search(m.city, "", a));
    assertThat(forA).containsEntry(m.l1, true).containsEntry(m.l2, true).containsEntry(m.l3, false);
    assertThat(flags(search(m.city, "", b))).doesNotContainValue(true).hasSize(4);
    call(get("/api/v1/properties/" + m.l1), a).andExpect(jsonPath("$.isShortlisted").value(true));
    call(get("/api/v1/properties/" + m.l1), b).andExpect(jsonPath("$.isShortlisted").value(false));
    call(get("/api/v1/properties/" + m.l1), null)
        .andExpect(jsonPath("$.isShortlisted").doesNotExist());
    call(get("/api/v1/me/properties"), m.owner)
        .andExpect(jsonPath("$.items[0].isShortlisted").value(false));

    // newest saved first; later status changes stay visible, deleted listings disappear
    call(get("/api/v1/me/shortlist"), a)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(2))
        .andExpect(jsonPath("$.items[0].id").value(m.l2))
        .andExpect(jsonPath("$.items[0].isShortlisted").value(true))
        .andExpect(jsonPath("$.items[1].id").value(m.l1));
    call(get("/api/v1/me/shortlist"), b).andExpect(jsonPath("$.totalItems").value(0));
    jdbc.update("update properties set status = 'RENTED' where public_id = ?", m.l2);
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", m.l1);
    call(get("/api/v1/me/shortlist"), a)
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].id").value(m.l2))
        .andExpect(jsonPath("$.items[0].status").value("RENTED"));

    // removal is idempotent, also for listings never saved or unknown
    call(delete(base + m.l2), a).andExpect(status().isNoContent());
    call(delete(base + m.l2), a).andExpect(status().isNoContent());
    call(delete(base + m.l3), a).andExpect(status().isNoContent());
    call(delete(base + Ulid.generate()), a).andExpect(status().isNoContent());
    call(get("/api/v1/me/shortlist"), a).andExpect(jsonPath("$.totalItems").value(0));
    call(get("/api/v1/me/shortlist"), null).andExpect(status().isUnauthorized());
  }

  private static Map<String, Boolean> flags(JsonNode page) {
    Map<String, Boolean> flags = new java.util.HashMap<>();
    page.get("items")
        .forEach(i -> flags.put(i.get("id").asText(), i.get("isShortlisted").asBoolean()));
    return flags;
  }

  @Test
  void shortlistIsCappedAndDeletedListingsDoNotCount() throws Exception {
    Caller owner = user();
    Caller saver = user();
    City c = city(true);
    String prefix = Ulid.generate().substring(0, 10);
    jdbc.update(
        "insert into properties (public_id, slug, posted_by_user_id, poster_type, transaction_type,"
            + " property_type, status, title, city_id, price, area_value, area_unit, area_sqft,"
            + " published_at)"
            + " with recursive n (i) as (select 1 union all select i + 1 from n where i < 501)"
            + " select concat(?, lpad(i, 16, '0')), 'cap', ?, 'OWNER', 'SALE', 'PLOT', 'ACTIVE',"
            + " 'Capacity plot', ?, 1000, 100, 'SQFT', 100, now(6) from n",
        prefix,
        owner.id(),
        c.id());
    jdbc.update(
        "insert into shortlists (user_id, property_id, created_at)"
            + " select ?, id, now(6) - interval 1 day from properties"
            + " where public_id like concat(?, '%')"
            + " and public_id <> concat(?, lpad(501, 16, '0'))",
        saver.id(), prefix, prefix);
    String last = prefix + "0".repeat(13) + "501";
    String first = prefix + "0".repeat(15) + "1";
    call(put("/api/v1/me/shortlist/" + last), saver)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SHORTLIST_FULL"));
    // already saved: still a no-op 204 at the cap
    call(put("/api/v1/me/shortlist/" + first), saver).andExpect(status().isNoContent());
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", first);
    call(put("/api/v1/me/shortlist/" + last), saver).andExpect(status().isNoContent());
    call(get("/api/v1/me/shortlist?size=1"), saver)
        .andExpect(jsonPath("$.totalItems").value(500))
        .andExpect(jsonPath("$.items[0].id").value(last));
  }

  @Test
  void statementCountDoesNotGrowWithResults() {
    Caller viewer = user();
    Caller owner = user();
    City few = city(true);
    City many = city(true);
    for (int i = 0; i < 8; i++) {
      City target = i < 2 ? few : many;
      long locality = locality(target, "loc-" + i);
      String id =
          insert(
              owner,
              target,
              new L(
                  "ACTIVE",
                  "SALE",
                  "APARTMENT",
                  1_000_000 + i,
                  2,
                  900,
                  null,
                  "OWNER",
                  "Statement count flat " + i,
                  null,
                  locality,
                  i));
      long pk =
          jdbc.queryForObject("select id from properties where public_id = ?", Long.class, id);
      jdbc.update(
          "insert into property_media (property_id, media_asset_id, sort_order, is_cover)"
              + " values (?, ?, 0, true)",
          pk,
          800_000L + pk);
      jdbc.update("insert into shortlists (user_id, property_id) values (?, ?)", viewer.id(), pk);
    }
    insert(
        owner,
        many,
        new L(
            "ACTIVE", "SALE", "APARTMENT", 1, 2, 900, null, "OWNER", "No locality", null, null, 0));
    Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      assertThat(searchService.search(viewer.publicId(), query(few), 0, 20).items()).hasSize(2);
      long forTwo = stats.getPrepareStatementCount();
      stats.clear();
      var page = searchService.search(viewer.publicId(), query(many), 0, 20);
      assertThat(page.items()).hasSize(7);
      assertThat(page.items()).allMatch(i -> i.isShortlisted() != null);
      long forSeven = stats.getPrepareStatementCount();
      assertThat(forSeven).isEqualTo(forTwo);
    } finally {
      stats.setStatisticsEnabled(false);
    }
  }

  private static SearchQuery query(City city) {
    return new SearchQuery(
        city.slug(), null, null, null, null, null, null, null, null, null, null, null, null);
  }

  @Test
  void queriesUseTheSearchIndexes() {
    Market m = new Market();
    Set<String> searchIndexes = Set.of("idx_search_main", "idx_search_locality", "ft_title_desc");
    List<SearchCriteria> cases =
        List.of(
            criteria(m.city.id(), Set.of(), null, Set.of(), null, SearchSort.NEWEST),
            criteria(
                m.city.id(),
                Set.of(),
                TransactionType.SALE,
                Set.of(PropertyType.APARTMENT),
                null,
                SearchSort.PRICE_ASC),
            criteria(m.city.id(), Set.of(m.a), TransactionType.SALE, Set.of(), null, null),
            criteria(m.city.id(), Set.of(), null, Set.of(), "corner", SearchSort.RELEVANCE));
    for (SearchCriteria criteria : cases) {
      SqlQuery sql = MysqlPropertySearch.toSql(criteria, Instant.now());
      Map<String, Object> params = new HashMap<>(sql.params());
      params.put("now", Timestamp.from((Instant) params.get("now")));
      Map<String, Object> plan = named.queryForMap("explain " + sql.select(), params);
      System.out.println("EXPLAIN " + criteria.sort() + " " + plan);
      assertThat(plan.get("type")).isNotEqualTo("ALL");
      assertThat(searchIndexes).contains((String) plan.get("key"));
    }
  }

  private static SearchCriteria criteria(
      long cityId,
      Set<Long> localities,
      TransactionType tx,
      Set<PropertyType> types,
      String text,
      SearchSort sort) {
    return new SearchCriteria(
        cityId,
        localities,
        null,
        tx,
        types,
        null,
        null,
        null,
        (BigDecimal) null,
        null,
        null,
        null,
        text,
        sort);
  }
}
