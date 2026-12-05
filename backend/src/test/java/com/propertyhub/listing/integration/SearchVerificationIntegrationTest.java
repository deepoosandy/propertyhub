package com.propertyhub.listing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * QA verification of T-009 against MySQL: parameter validation per contract, combined filters,
 * normalised area, privacy, visibility, hostile free text, paging, shortlist rules (small cap via
 * property override), isShortlisted per caller and response shapes.
 */
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = "app.listing.shortlist-max=3")
class SearchVerificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_877_700_000L);
  private static final AtomicInteger CITIES = new AtomicInteger();
  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
  private static final String SHORTLIST = "/api/v1/me/shortlist";

  private static final Set<String> SUMMARY_FIELDS =
      Set.of(
          "id",
          "slug",
          "title",
          "transactionType",
          "propertyType",
          "status",
          "price",
          "area",
          "bedrooms",
          "city",
          "locality",
          "coverImageUrl",
          "posterType",
          "isFeatured",
          "isShortlisted",
          "publishedAt",
          "version");

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;

  private record Caller(long id, String bearer) {}

  private record City(long id, String slug) {}

  private Caller user() {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'QA User', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(id, "Bearer " + tokens.issue(publicId, List.of("USER")).value());
  }

  private City city() {
    String slug = "qa-search-" + CITIES.incrementAndGet() + "-" + Ulid.generate().substring(20);
    slug = slug.toLowerCase();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, bigha_in_sqft,"
            + " biswa_in_sqft) select ?, id, 'QA Town', ?, true, 8740.00, 437.00"
            + " from states where code = 'UP'",
        Ulid.generate(),
        slug);
    return new City(
        jdbc.queryForObject("select id from cities where slug = ?", Long.class, slug), slug);
  }

  private long locality(City city, String slug, boolean active) {
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, is_active) values (?, ?, ?, ?, ?)",
        Ulid.generate(),
        city.id(),
        slug,
        slug,
        active);
    return jdbc.queryForObject(
        "select id from localities where city_id = ? and slug = ?", Long.class, city.id(), slug);
  }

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
      Long localityId,
      int minutesAgo) {}

  private static L active(long price, Long locality, int minutesAgo) {
    return new L(
        "ACTIVE",
        "SALE",
        "APARTMENT",
        price,
        2,
        1000,
        "FURNISHED",
        "OWNER",
        "Plain home",
        locality,
        minutesAgo);
  }

  private String insert(Caller owner, City city, L l) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into properties (public_id, slug, posted_by_user_id, poster_type, transaction_type,"
            + " property_type, status, title, description, city_id, locality_id, price, area_value,"
            + " area_unit, area_sqft, bedrooms, furnishing, published_at, address_line, latitude,"
            + " longitude) values (?, 'qa-slug', ?, ?, ?, ?, ?, ?, 'Some description', ?, ?, ?,"
            + " ?, 'SQFT', ?, ?, ?, ?, 'House 12, Secret Lane', 26.850000, 80.950000)",
        publicId,
        owner.id(),
        l.poster(),
        l.transaction(),
        l.type(),
        l.status(),
        l.title(),
        city.id(),
        l.localityId(),
        l.price(),
        l.sqft(),
        l.sqft(),
        l.bedrooms(),
        l.furnishing(),
        Timestamp.from(NOW.minus(l.minutesAgo(), ChronoUnit.MINUTES)));
    return publicId;
  }

  private ResultActions call(MockHttpServletRequestBuilder request, Caller c) throws Exception {
    if (c != null) {
      request.header("Authorization", c.bearer());
    }
    return mvc.perform(request);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private JsonNode search(City city, String params, Caller c) throws Exception {
    return read(
        call(get("/api/v1/properties?city=" + city.slug() + params), c).andExpect(status().isOk()));
  }

  private List<String> ids(City city, String params) throws Exception {
    List<String> ids = new ArrayList<>();
    search(city, params, null).get("items").forEach(i -> ids.add(i.get("id").asText()));
    return ids;
  }

  // ------------------------------------------------------------------ validation

  @Test
  void everyInvalidParameterIs400ValidationFailed() throws Exception {
    City c = city();
    String base = "/api/v1/properties?city=" + c.slug();
    String tooMany =
        IntStream.rangeClosed(1, 21).mapToObj(i -> "l" + i).collect(Collectors.joining(","));
    List<String> invalid =
        List.of(
            "&minPrice=-1",
            "&maxPrice=-5",
            "&minAreaSqft=-0.5",
            "&maxAreaSqft=-1",
            "&bedrooms=21",
            "&bedrooms=-1",
            "&q=" + "a".repeat(101),
            "&localities=" + tooMany,
            "&size=0",
            "&size=51",
            "&page=-1");
    for (String params : invalid) {
      call(get(base + params), null)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
    call(get(base + "&q=" + "a".repeat(100)), null).andExpect(status().isOk());
    call(get(base + "&size=50"), null).andExpect(status().isOk());
    call(get(base + "&minAreaSqft=10&maxAreaSqft=5"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_RANGE"));
    // past the last page but inside the 10000 result window: empty, not an error
    call(get(base + "&page=200&size=50"), null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));
    // beyond the result window (page * size > 10000)
    call(get(base + "&page=100000000&size=50"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("page"));
  }

  @Test
  void unparseableValuesAndMissingCityAre400() throws Exception {
    City c = city();
    String base = "/api/v1/properties?city=" + c.slug();
    List<String> invalid =
        List.of(
            "&transactionType=LEASE",
            "&propertyTypes=APARTMENT,CASTLE",
            "&furnishing=HALF",
            "&posterType=AGENT",
            "&sort=CHEAPEST",
            "&bedrooms=two",
            "&minPrice=abc",
            "&page=x");
    for (String params : invalid) {
      call(get(base + params), null)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(jsonPath("$.errors[0].code").value("TYPE_MISMATCH"));
    }
    call(get("/api/v1/properties"), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("city"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    call(get("/api/v1/properties?city="), null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  // ------------------------------------------------------------------ filters

  @Test
  void allFiltersCombinedMatchOnlyTheExactListing() throws Exception {
    Caller owner = user();
    City c = city();
    long a = locality(c, "alpha", true);
    long b = locality(c, "beta", true);
    long other = locality(c, "gamma", true);
    String hit =
        insert(
            owner,
            c,
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                1));
    String hit2 =
        insert(
            owner,
            c,
            new L(
                "ACTIVE",
                "SALE",
                "APARTMENT",
                7_000_000,
                4,
                1800,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden apartment north",
                b,
                2));
    // each differs from hit in exactly one dimension
    List<L> misses =
        List.of(
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                other,
                3),
            new L(
                "ACTIVE",
                "RENT",
                "VILLA",
                8_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "PLOT",
                8_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                9_500_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                4_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                2,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                null,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                900,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                5000,
                "SEMI_FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                2000,
                "FURNISHED",
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                2000,
                null,
                "BROKER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "OWNER",
                "Garden villa east",
                a,
                3),
            new L(
                "ACTIVE",
                "SALE",
                "VILLA",
                8_000_000,
                3,
                2000,
                "SEMI_FURNISHED",
                "BROKER",
                "Lakeside villa east",
                a,
                3));
    for (L miss : misses) {
      insert(owner, c, miss);
    }
    String all =
        "&localities=alpha,beta&transactionType=SALE&propertyTypes=VILLA,APARTMENT"
            + "&minPrice=5000000&maxPrice=9000000&bedrooms=3,4&minAreaSqft=1000&maxAreaSqft=3000"
            + "&furnishing=SEMI_FURNISHED&posterType=BROKER&q=garden&sort=PRICE_DESC";
    assertThat(ids(c, all)).containsExactly(hit, hit2);
    assertThat(ids(c, all.replace("bedrooms=3,4", "bedrooms=3"))).containsExactly(hit);
    // bounds are inclusive
    assertThat(
            ids(
                c,
                all.replace(
                    "minPrice=5000000&maxPrice=9000000", "minPrice=8000000&maxPrice=8000000")))
        .containsExactly(hit);
    assertThat(
            ids(
                c,
                all.replace(
                    "minAreaSqft=1000&maxAreaSqft=3000", "minAreaSqft=2000&maxAreaSqft=2000")))
        .containsExactly(hit);
  }

  @Test
  void areaFilterUsesNormalisedSqftForBigha() throws Exception {
    Caller owner = user();
    City c = city();
    locality(c, "main-market", true);
    String body =
        """
        {"transactionType":"SALE","propertyType":"AGRICULTURAL_LAND","title":"Farm land for sale",
         "description":"Fertile land","citySlug":"%s","localitySlug":"main-market",
         "price":2500000,"area":{"value":2,"unit":"BIGHA"},"amenities":[]}
        """
            .formatted(c.slug());
    String id =
        read(call(
                    post("/api/v1/properties")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                    owner)
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    jdbc.update(
        "update properties set status = 'ACTIVE', published_at = now(6) where public_id = ?", id);
    // 2 bigha = 17480 sq ft in this city (raw value 2 must not be compared)
    assertThat(ids(c, "&minAreaSqft=17000&maxAreaSqft=18000")).containsExactly(id);
    assertThat(ids(c, "&maxAreaSqft=100")).isEmpty();
    assertThat(ids(c, "&minAreaSqft=17480.01")).isEmpty();
    JsonNode area = search(c, "", null).get("items").get(0).get("area");
    assertThat(area.get("unit").asText()).isEqualTo("BIGHA");
    assertThat(area.get("value").decimalValue()).isEqualByComparingTo("2");
    assertThat(area.get("sqft").decimalValue()).isEqualByComparingTo("17480");
  }

  @Test
  void onlyActiveNotDeletedListingsOfTheCityAreFound() throws Exception {
    Caller owner = user();
    City c = city();
    long open = locality(c, "open", true);
    long closed = locality(c, "closed", false);
    String visible = insert(owner, c, active(1_000_000, open, 1));
    String inClosedLocality = insert(owner, c, active(1_000_000, closed, 2));
    for (String s :
        List.of(
            "DRAFT",
            "PENDING_REVIEW",
            "PAUSED",
            "REJECTED",
            "SUSPENDED",
            "SOLD",
            "RENTED",
            "EXPIRED")) {
      insert(
          owner,
          c,
          new L(
              s,
              "SALE",
              "APARTMENT",
              1_000_000,
              2,
              1000,
              "FURNISHED",
              "OWNER",
              "Plain home",
              open,
              0));
    }
    String deleted = insert(owner, c, active(1_000_000, open, 0));
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", deleted);

    // contract: listings in an inactive locality are hidden with or without a locality filter
    assertThat(inClosedLocality).isNotNull();
    assertThat(ids(c, "")).containsExactly(visible);
    assertThat(ids(c, "&localities=open")).containsExactly(visible);
    assertThat(ids(c, "&localities=closed")).isEmpty();
    assertThat(ids(c, "&localities=open,closed")).containsExactly(visible);
    assertThat(search(c, "", null).get("totalItems").asLong()).isEqualTo(1);
  }

  @Test
  void searchResultsNeverExposeAddressOrCoordinates() throws Exception {
    Caller owner = user();
    City c = city();
    String hidden = insert(owner, c, active(1_000_000, null, 1));
    String shown = insert(owner, c, active(1_000_000, null, 2));
    jdbc.update("update properties set show_exact_location = true where public_id = ?", shown);
    Caller viewer = user();
    for (Caller caller : new Caller[] {null, viewer}) {
      String raw =
          call(get("/api/v1/properties?city=" + c.slug()), caller)
              .andReturn()
              .getResponse()
              .getContentAsString();
      assertThat(raw).doesNotContain("Secret Lane").doesNotContain("26.85").doesNotContain("80.95");
    }
    call(get("/api/v1/properties/" + hidden), viewer)
        .andExpect(jsonPath("$.details.addressLine").doesNotExist())
        .andExpect(jsonPath("$.details.latitude").doesNotExist());
    call(get("/api/v1/properties/" + shown), null)
        .andExpect(jsonPath("$.details.addressLine").value("House 12, Secret Lane"));
  }

  @Test
  void hostileFreeTextNeverErrors() throws Exception {
    Caller owner = user();
    City c = city();
    String plain = insert(owner, c, active(1_000_000, null, 1));
    String hindi =
        insert(
            owner,
            c,
            new L(
                "ACTIVE",
                "SALE",
                "APARTMENT",
                1_000_000,
                2,
                1000,
                "FURNISHED",
                "OWNER",
                "सुंदर मकान गोमती",
                null,
                2));
    List<String> hostile =
        List.of(
            "+",
            "-",
            "*",
            "\"",
            "@",
            ">",
            "<",
            "(",
            ")",
            "~",
            "'",
            "''",
            "' or 1=1 --",
            "\"unclosed",
            "home*",
            "+home -plain",
            "(home)",
            "@3 home",
            ">home <plain",
            "a@b.com",
            "%",
            "_",
            "\\",
            ";drop table properties;",
            "😀🏠",
            "home 😀",
            "सुंदर मकान",
            "मकान",
            "   ",
            "\u0000",
            "naïve café");
    for (String q : hostile) {
      call(get("/api/v1/properties").param("city", c.slug()).param("q", q), null)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.items").isArray());
    }
    // nothing left after stripping: behaves like no q
    JsonNode onlyOperators =
        read(
            call(
                get("/api/v1/properties").param("city", c.slug()).param("q", "+-*()\"@<>~"), null));
    assertThat(onlyOperators.get("totalItems").asLong()).isEqualTo(2);
    JsonNode devanagari =
        read(call(get("/api/v1/properties").param("city", c.slug()).param("q", "मकान"), null));
    assertThat(devanagari.get("items").get(0).get("id").asText()).isEqualTo(hindi);
    assertThat(devanagari.get("totalItems").asLong()).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from properties", Long.class)).isPositive();
    assertThat(plain).isNotNull();
  }

  // ------------------------------------------------------------------ sorting and paging

  @Test
  void everySortPagesWithoutDuplicatesOrGaps() throws Exception {
    Caller owner = user();
    City c = city();
    // ties on price and on publish time
    for (int i = 0; i < 9; i++) {
      insert(
          owner,
          c,
          new L(
              "ACTIVE",
              "SALE",
              "APARTMENT",
              i % 2 == 0 ? 1_000_000 : 2_000_000,
              2,
              1000,
              "FURNISHED",
              "OWNER",
              "Garden home " + i,
              null,
              i % 3));
    }
    for (String sort : List.of("RELEVANCE", "NEWEST", "PRICE_ASC", "PRICE_DESC")) {
      for (String q : List.of("", "&q=garden")) {
        List<String> all = ids(c, "&size=50&sort=" + sort + q);
        assertThat(all).hasSize(9);
        List<String> paged = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
          JsonNode page = search(c, "&size=3&page=" + p + "&sort=" + sort + q, null);
          assertThat(page.get("totalItems").asLong()).isEqualTo(9);
          assertThat(page.get("totalPages").asInt()).isEqualTo(3);
          page.get("items").forEach(i -> paged.add(i.get("id").asText()));
        }
        assertThat(paged).as(sort + q).isEqualTo(all);
        assertThat(new HashSet<>(paged)).hasSize(9);
      }
    }
    List<Long> prices = new ArrayList<>();
    search(c, "&sort=PRICE_ASC", null)
        .get("items")
        .forEach(i -> prices.add(i.get("price").asLong()));
    assertThat(prices).isSorted();
  }

  // ------------------------------------------------------------------ shortlist

  @Test
  void shortlistAuthValidationAndIdempotency() throws Exception {
    Caller owner = user();
    City c = city();
    String l1 = insert(owner, c, active(1_000_000, null, 1));
    call(get(SHORTLIST), null).andExpect(status().isUnauthorized());
    call(put(SHORTLIST + "/" + l1), null).andExpect(status().isUnauthorized());
    call(delete(SHORTLIST + "/" + l1), null).andExpect(status().isUnauthorized());
    Caller a = user();
    call(put(SHORTLIST + "/not-a-ulid"), a).andExpect(status().isBadRequest());
    call(get(SHORTLIST + "?size=51"), a).andExpect(status().isBadRequest());
    call(get(SHORTLIST + "?size=0"), a).andExpect(status().isBadRequest());
    call(get(SHORTLIST + "?page=-1"), a).andExpect(status().isBadRequest());
    call(put(SHORTLIST + "/" + l1), a).andExpect(status().isNoContent());
    call(put(SHORTLIST + "/" + l1), a).andExpect(status().isNoContent());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from shortlists where user_id = ?", Long.class, a.id()))
        .isEqualTo(1);
    call(delete(SHORTLIST + "/" + insert(owner, c, active(5, null, 1))), a)
        .andExpect(status().isNoContent());
  }

  @Test
  void shortlistCapIsConfigurableAndUsersAreIsolated() throws Exception {
    Caller owner = user();
    City c = city();
    List<String> ls = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      ls.add(insert(owner, c, active(1_000_000 + i, null, i + 1)));
    }
    Caller a = user();
    Caller b = user();
    for (int i = 0; i < 3; i++) {
      call(put(SHORTLIST + "/" + ls.get(i)), a).andExpect(status().isNoContent());
    }
    call(put(SHORTLIST + "/" + ls.get(3)), a)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SHORTLIST_FULL"));
    call(put(SHORTLIST + "/" + ls.get(0)), a).andExpect(status().isNoContent());
    // b is unaffected by a's full list and b's removal never touches a's entries
    call(put(SHORTLIST + "/" + ls.get(3)), b).andExpect(status().isNoContent());
    call(delete(SHORTLIST + "/" + ls.get(0)), b).andExpect(status().isNoContent());
    call(get(SHORTLIST), a).andExpect(jsonPath("$.totalItems").value(3));
    call(get(SHORTLIST), b)
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].id").value(ls.get(3)));
    // after a removal there is room again
    call(delete(SHORTLIST + "/" + ls.get(1)), a).andExpect(status().isNoContent());
    call(put(SHORTLIST + "/" + ls.get(3)), a).andExpect(status().isNoContent());
  }

  @Test
  void shortlistKeepsNonActiveWithStatusButNotDeletedAndRejectsNonActiveAdds() throws Exception {
    Caller owner = user();
    City c = city();
    String sold = insert(owner, c, active(1_000_000, null, 1));
    String paused = insert(owner, c, active(1_000_000, null, 2));
    String gone = insert(owner, c, active(1_000_000, null, 3));
    Caller a = user();
    for (String id : List.of(sold, paused, gone)) {
      call(put(SHORTLIST + "/" + id), a).andExpect(status().isNoContent());
    }
    jdbc.update("update properties set status = 'SOLD' where public_id = ?", sold);
    jdbc.update("update properties set status = 'PAUSED' where public_id = ?", paused);
    jdbc.update("update properties set deleted_at = now(6) where public_id = ?", gone);
    JsonNode page = read(call(get(SHORTLIST), a).andExpect(status().isOk()));
    assertThat(page.get("totalItems").asLong()).isEqualTo(2);
    Set<String> statuses = new HashSet<>();
    page.get("items")
        .forEach(i -> statuses.add(i.get("id").asText() + ":" + i.get("status").asText()));
    assertThat(statuses).containsExactlyInAnyOrder(sold + ":SOLD", paused + ":PAUSED");
    for (String s :
        List.of(
            "DRAFT",
            "PENDING_REVIEW",
            "PAUSED",
            "REJECTED",
            "SUSPENDED",
            "SOLD",
            "RENTED",
            "EXPIRED")) {
      String id =
          insert(
              owner,
              c,
              new L(s, "SALE", "APARTMENT", 1_000_000, 2, 1000, null, "OWNER", "x", null, 0));
      call(put(SHORTLIST + "/" + id), user())
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    }
  }

  @Test
  void isShortlistedPerCallerOnSearchDetailsAndMyListings() throws Exception {
    Caller owner = user();
    City c = city();
    String l1 = insert(owner, c, active(1_000_000, null, 1));
    Caller a = user();
    call(put(SHORTLIST + "/" + l1), owner).andExpect(status().isNoContent());
    search(c, "", owner)
        .get("items")
        .forEach(i -> assertThat(i.get("isShortlisted").asBoolean()).isTrue());
    search(c, "", a)
        .get("items")
        .forEach(i -> assertThat(i.get("isShortlisted").asBoolean()).isFalse());
    search(c, "", null).get("items").forEach(i -> assertThat(i.has("isShortlisted")).isFalse());
    call(get("/api/v1/me/properties"), owner)
        .andExpect(jsonPath("$.items[0].isShortlisted").value(true));
    call(get("/api/v1/me/properties"), a).andExpect(jsonPath("$.items.length()").value(0));
    call(get("/api/v1/properties/" + l1), owner).andExpect(jsonPath("$.isShortlisted").value(true));
    call(get("/api/v1/properties/" + l1), a).andExpect(jsonPath("$.isShortlisted").value(false));
    // an invalid bearer on a public endpoint is not silently treated as anonymous
    call(get("/api/v1/properties?city=" + c.slug()).header("Authorization", "Bearer junk"), null)
        .andExpect(status().isUnauthorized());
  }

  // ------------------------------------------------------------------ shapes and amenities

  @Test
  void searchResponseMatchesPropertySummaryPage() throws Exception {
    Caller owner = user();
    City c = city();
    long loc = locality(c, "shape", true);
    insert(owner, c, active(1_234_567, loc, 1));
    JsonNode page = search(c, "", user());
    assertThat(page.get("page").isInt()).isTrue();
    assertThat(page.get("size").asInt()).isEqualTo(20);
    assertThat(page.get("totalItems").isIntegralNumber()).isTrue();
    assertThat(page.get("totalPages").isInt()).isTrue();
    JsonNode item = page.get("items").get(0);
    Set<String> names = new HashSet<>();
    item.propertyNames().forEach(names::add);
    assertThat(SUMMARY_FIELDS).containsAll(names);
    assertThat(names).contains("id", "title", "price", "area", "city", "status", "isShortlisted");
    assertThat(item.get("id").asText()).matches("[0-9A-HJKMNP-TV-Z]{26}");
    assertThat(item.get("price").isIntegralNumber()).isTrue();
    assertThat(item.get("price").asLong()).isEqualTo(1_234_567);
    assertThat(item.get("isFeatured").isBoolean()).isTrue();
    assertThat(item.get("isShortlisted").isBoolean()).isTrue();
    assertThat(item.get("version").isInt()).isTrue();
    assertThat(item.get("publishedAt").isString()).isTrue();
    assertThat(item.get("area").get("sqft").isNumber()).isTrue();
    assertThat(item.get("city").get("slug").asText()).isEqualTo(c.slug());
    assertThat(item.get("locality").get("slug").asText()).isEqualTo("shape");
  }

  @Test
  void amenitiesAreCachedAndOrderedByCategoryThenLabelNullLast() throws Exception {
    String code = "QA_" + Ulid.generate().substring(16);
    jdbc.update(
        "insert into amenities (code, label, category) values (?, 'AAA Uncategorised', null)",
        code);
    JsonNode list =
        read(
            call(get("/api/v1/amenities"), null)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=3600, public")));
    List<String> keys = new ArrayList<>();
    boolean seenNull = false;
    for (JsonNode a : list) {
      assertThat(a.has("code")).isTrue();
      assertThat(a.has("label")).isTrue();
      boolean isNull = !a.hasNonNull("category");
      if (seenNull) {
        assertThat(isNull).as("null category last").isTrue();
      }
      seenNull |= isNull;
      if (!isNull) {
        keys.add(a.get("category").asText() + "\u0000" + a.get("label").asText());
      }
    }
    assertThat(seenNull).isTrue();
    assertThat(list.size()).isGreaterThan(1);
    assertThat(keys).isSorted();
    call(get("/api/v1/amenities"), user()).andExpect(status().isOk());
  }
}
