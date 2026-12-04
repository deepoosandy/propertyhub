package com.propertyhub.listing.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.media.TestImages;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Verification of T-004 against MySQL: authz (404 for non-posters), status matrix, owner limit per
 * status, broker verification, re-review on edits after a database round trip, media rules,
 * location rules, area units, paging, soft delete and the contract shape of the responses.
 */
@Testcontainers(disabledWithoutDocker = true)
class ListingVerificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_844_400_000L);
  private static final AtomicInteger IMAGE_SIZE = new AtomicInteger(300);
  private static final AtomicInteger CITY_SEQ = new AtomicInteger();
  private static final String BASE = "/api/v1/properties/";

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;

  private record Caller(long id, String bearer) {}

  private Caller user(String... extraRoles) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Verify User', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    for (String role : extraRoles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role);
    }
    List<String> roles = new ArrayList<>(List.of("USER"));
    roles.addAll(List.of(extraRoles));
    return new Caller(id, "Bearer " + tokens.issue(publicId, roles).value());
  }

  private void brokerProfile(Caller c, String verificationStatus) {
    jdbc.update(
        "insert into broker_profiles (user_id, operating_city_ids, verification_status,"
            + " created_at, updated_at) values (?, '[1]', ?, now(6), now(6))"
            + " on duplicate key update verification_status = values(verification_status)",
        c.id(),
        verificationStatus);
  }

  private static String body(String overrides) {
    return """
    {"transactionType":"SALE","propertyType":"APARTMENT","title":"Verification flat for sale",
     "description":"Corner flat","citySlug":"lucknow","localitySlug":"gomti-nagar",
     "addressLine":"Vibhuti Khand","pincode":"226010","price":5000000,
     "area":{"value":1200,"unit":"SQFT"},"bedrooms":2,"amenities":["LIFT","PARKING"]%s}
    """
        .formatted(overrides.isEmpty() ? "" : "," + overrides);
  }

  private ResultActions call(AbstractMockHttpServletRequestBuilder<?> request, Caller c)
      throws Exception {
    if (c != null) {
      request.header("Authorization", c.bearer());
    }
    return mvc.perform(request);
  }

  private ResultActions send(MockHttpServletRequestBuilder request, Caller c, String content)
      throws Exception {
    return call(request.contentType(MediaType.APPLICATION_JSON).content(content), c);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private String create(Caller c, String overrides) throws Exception {
    return read(send(post("/api/v1/properties"), c, body(overrides))
            .andExpect(status().isCreated()))
        .get("id")
        .asText();
  }

  private String upload(Caller c) throws Exception {
    int size = IMAGE_SIZE.incrementAndGet();
    MockMultipartFile file =
        new MockMultipartFile("file", "p.jpg", "image/jpeg", TestImages.jpeg(size * 4, size * 3));
    return read(call(multipart("/api/v1/media").file(file), c).andExpect(status().isCreated()))
        .get("id")
        .asText();
  }

  private void forceStatus(String publicId, String status) {
    jdbc.update("update properties set status = ? where public_id = ?", status, publicId);
  }

  private int version(String id, Caller c) throws Exception {
    return read(call(get(BASE + id), c).andExpect(status().isOk())).get("version").asInt();
  }

  private String dbStatus(String id) {
    return jdbc.queryForObject(
        "select status from properties where public_id = ?", String.class, id);
  }

  // ---------------------------------------------------------------- authz

  @Test
  void nonPosterGetsNotFoundOnEveryActionAndStaffCanReadHiddenListings() throws Exception {
    Caller owner = user();
    Caller other = user();
    Caller verifiedBroker = user("BROKER");
    brokerProfile(verifiedBroker, "VERIFIED");
    Caller moderator = user("MODERATOR");
    Caller admin = user("ADMIN");
    String id = create(owner, "");
    String photo = upload(other);

    for (Caller stranger : List.of(other, verifiedBroker)) {
      call(get(BASE + id), stranger).andExpect(status().isNotFound());
      send(put(BASE + id), stranger, body("\"version\":0"))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
      call(delete(BASE + id), stranger).andExpect(status().isNotFound());
      call(post(BASE + id + "/submit"), stranger).andExpect(status().isNotFound());
      send(post(BASE + id + "/status"), stranger, "{\"action\":\"PAUSE\"}")
          .andExpect(status().isNotFound());
      send(put(BASE + id + "/media"), stranger, "{\"items\":[{\"mediaId\":\"" + photo + "\"}]}")
          .andExpect(status().isNotFound());
    }
    // moderators/admins do not act as poster either
    call(post(BASE + id + "/submit"), moderator).andExpect(status().isNotFound());
    call(delete(BASE + id), admin).andExpect(status().isNotFound());

    for (String hidden : List.of("DRAFT", "PENDING_REVIEW", "PAUSED", "REJECTED", "SOLD")) {
      forceStatus(id, hidden);
      call(get(BASE + id), null).andExpect(status().isNotFound());
      call(get(BASE + id), other).andExpect(status().isNotFound());
      call(get(BASE + id), owner).andExpect(status().isOk());
      call(get(BASE + id), moderator)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value(hidden));
      call(get(BASE + id), admin).andExpect(status().isOk());
    }
    forceStatus(id, "ACTIVE");
    call(get(BASE + id), null).andExpect(status().isOk());
    call(get(BASE + id), other).andExpect(status().isOk());
    assertThat(dbStatus(id)).isEqualTo("ACTIVE");
  }

  @Test
  void unknownAndMalformedIdsAndAnonymousWrites() throws Exception {
    Caller owner = user();
    call(get(BASE + Ulid.generate()), owner).andExpect(status().isNotFound());
    call(get(BASE + "not-a-ulid"), owner).andExpect(status().isBadRequest());
    send(post("/api/v1/properties"), null, body("")).andExpect(status().isUnauthorized());
    call(get("/api/v1/me/properties"), null).andExpect(status().isUnauthorized());
  }

  // ---------------------------------------------------------------- status machine

  @Test
  void everyStatusActionFromEveryStatus() throws Exception {
    Caller owner = user();
    String sale = create(owner, "");
    String rent =
        create(owner, "\"transactionType\":\"RENT\",\"title\":\"Verification flat for rent\"");
    Map<String, String> allowedSale =
        Map.of(
            "ACTIVE:PAUSE", "PAUSED",
            "PAUSED:RESUME", "ACTIVE",
            "ACTIVE:MARK_SOLD", "SOLD",
            "PAUSED:MARK_SOLD", "SOLD",
            "EXPIRED:RENEW", "PENDING_REVIEW"); // REQ-002 rule 6
    Map<String, String> allowedRent =
        Map.of(
            "ACTIVE:PAUSE", "PAUSED",
            "PAUSED:RESUME", "ACTIVE",
            "ACTIVE:MARK_RENTED", "RENTED",
            "PAUSED:MARK_RENTED", "RENTED",
            "EXPIRED:RENEW", "PENDING_REVIEW"); // REQ-002 rule 6
    List<String> statuses =
        List.of(
            "DRAFT",
            "PENDING_REVIEW",
            "ACTIVE",
            "PAUSED",
            "REJECTED",
            "SUSPENDED",
            "SOLD",
            "RENTED",
            "EXPIRED");
    List<String> actions = List.of("PAUSE", "RESUME", "MARK_SOLD", "MARK_RENTED", "RENEW");
    for (var entry : Map.of(sale, allowedSale, rent, allowedRent).entrySet()) {
      String id = entry.getKey();
      for (String from : statuses) {
        for (String action : actions) {
          forceStatus(id, from);
          if ("RENEW".equals(action)) {
            // the owner's other listing must not use up the 1 free active listing
            forceStatus(id.equals(sale) ? rent : sale, "DRAFT");
          }
          String target = entry.getValue().get(from + ":" + action);
          ResultActions r =
              send(post(BASE + id + "/status"), owner, "{\"action\":\"" + action + "\"}");
          if (target == null) {
            r.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
            assertThat(dbStatus(id)).as(from + " " + action).isEqualTo(from);
          } else {
            r.andExpect(status().isOk()).andExpect(jsonPath("$.status").value(target));
          }
        }
      }
    }
    send(post(BASE + sale + "/status"), owner, "{\"action\":\"DELETE\"}")
        .andExpect(status().isBadRequest());
    send(post(BASE + sale + "/status"), owner, "{}").andExpect(status().isBadRequest());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"PENDING_REVIEW", "ACTIVE", "PAUSED", "SUSPENDED", "SOLD", "RENTED", "EXPIRED"})
  void submitOnlyFromDraftOrRejected(String from) throws Exception {
    Caller owner = user();
    String id = create(owner, "");
    forceStatus(id, from);
    call(post(BASE + id + "/submit"), owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    forceStatus(id, "REJECTED");
    call(post(BASE + id + "/submit"), owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
  }

  // ---------------------------------------------------------------- owner limit

  @ParameterizedTest
  @CsvSource({
    "PENDING_REVIEW, true",
    "ACTIVE, true",
    "PAUSED, true",
    "DRAFT, false",
    "REJECTED, false",
    "SOLD, false",
    "RENTED, false",
    "SUSPENDED, false",
    "EXPIRED, false"
  })
  void ownerLimitCountsOnlyReviewActiveAndPaused(String existing, boolean blocks) throws Exception {
    Caller owner = user();
    String first = create(owner, "");
    String second = create(owner, "\"title\":\"Second verification flat\"");
    forceStatus(first, existing);
    ResultActions r = call(post(BASE + second + "/submit"), owner);
    if (blocks) {
      r.andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"));
      assertThat(dbStatus(second)).isEqualTo("DRAFT");
      // a soft-deleted counted listing frees the slot
      call(delete(BASE + first), owner).andExpect(status().isNoContent());
      call(post(BASE + second + "/submit"), owner).andExpect(status().isOk());
    } else {
      r.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
    }
  }

  @Test
  void ownerLimitIsPerUser() throws Exception {
    Caller a = user();
    Caller b = user();
    String aId = create(a, "");
    forceStatus(aId, "ACTIVE");
    String bId = create(b, "");
    call(post(BASE + bId + "/submit"), b).andExpect(status().isOk());
  }

  // ---------------------------------------------------------------- brokers

  @ParameterizedTest
  @ValueSource(strings = {"UNVERIFIED", "PENDING", "REJECTED"})
  void unverifiedBrokerCannotCreateOrSubmit(String verification) throws Exception {
    Caller broker = user("BROKER");
    brokerProfile(broker, "VERIFIED");
    String id = create(broker, "");
    brokerProfile(broker, verification);
    send(post("/api/v1/properties"), broker, body(""))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));
    call(post(BASE + id + "/submit"), broker)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));
    assertThat(dbStatus(id)).isEqualTo("DRAFT");
    brokerProfile(broker, "VERIFIED");
    call(post(BASE + id + "/submit"), broker).andExpect(status().isOk());
  }

  @Test
  void brokerWithoutProfileIsBlocked() throws Exception {
    Caller broker = user("BROKER");
    send(post("/api/v1/properties"), broker, body(""))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));
  }

  // ---------------------------------------------------------------- edits (rule 4)

  private static final String RICH =
      "\"latitude\":26.8512,\"longitude\":80.9462,\"landmark\":\"Near park\","
          + "\"area\":{\"value\":1200.5,\"unit\":\"SQFT\"},\"bathrooms\":2,\"floorNumber\":3,"
          + "\"totalFloors\":10,\"furnishing\":\"SEMI_FURNISHED\",\"facing\":\"NE\","
          + "\"possessionStatus\":\"READY\",\"availableFrom\":\"2027-01-15\","
          + "\"ownershipType\":\"FREEHOLD\",\"showExactLocation\":false,"
          + "\"attributes\":{\"parkingSlots\":2,\"corner\":true,\"note\":\"east\",\"ratio\":1.5}";

  @ParameterizedTest
  @ValueSource(strings = {"ACTIVE", "PAUSED"})
  void pricingOnlyEditAfterReloadKeepsLiveStatus(String live) throws Exception {
    Caller owner = user();
    String id = create(owner, RICH);
    forceStatus(id, live);
    int v = version(id, owner);
    send(
            put(BASE + id),
            owner,
            body(
                RICH
                    + ",\"price\":4500000,\"priceNegotiable\":true,\"maintenanceMonthly\":2500,"
                    + "\"securityDeposit\":10000,\"version\":"
                    + v))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value(live))
        .andExpect(jsonPath("$.price").value(4500000));
    assertThat(dbStatus(id)).isEqualTo(live);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"bedrooms\":3",
        "\"title\":\"Renamed verification flat\"",
        "\"description\":\"Changed\"",
        "\"propertyType\":\"BUILDER_FLOOR\"",
        "\"localitySlug\":\"hazratganj\"",
        "\"addressLine\":\"Other road\"",
        "\"area\":{\"value\":1300,\"unit\":\"SQFT\"}",
        "\"amenities\":[\"LIFT\"]",
        "\"attributes\":{\"parkingSlots\":3}",
        "\"furnishing\":\"FURNISHED\""
      })
  void anyNonPriceEditOfActiveListingGoesToReview(String change) throws Exception {
    Caller owner = user();
    String id = create(owner, "");
    forceStatus(id, "ACTIVE");
    int v = version(id, owner);
    send(put(BASE + id), owner, body(change + ",\"version\":" + v))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
    call(get(BASE + id), null).andExpect(status().isNotFound());
  }

  @ParameterizedTest
  @ValueSource(strings = {"SUSPENDED", "SOLD", "RENTED", "EXPIRED"})
  void closedListingsCannotBeEditedOrGetPhotos(String closed) throws Exception {
    Caller owner = user();
    String id = create(owner, "");
    String photo = upload(owner);
    forceStatus(id, closed);
    int v = version(id, owner);
    send(put(BASE + id), owner, body("\"price\":1,\"version\":" + v))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_EDITABLE"));
    send(put(BASE + id + "/media"), owner, "{\"items\":[{\"mediaId\":\"" + photo + "\"}]}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_EDITABLE"));
  }

  @Test
  void updateWithoutVersionIsBadRequest() throws Exception {
    Caller owner = user();
    String id = create(owner, "");
    send(put(BASE + id), owner, body(""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VERSION_REQUIRED"));
  }

  @Test
  void samePhotosOnActiveListingKeepItLive() throws Exception {
    Caller owner = user();
    String id = create(owner, "");
    String a = upload(owner);
    String b = upload(owner);
    String items =
        "{\"items\":[{\"mediaId\":\"%s\",\"caption\":\"Hall\"},{\"mediaId\":\"%s\",\"isCover\":true}]}"
            .formatted(a, b);
    send(put(BASE + id + "/media"), owner, items).andExpect(status().isOk());
    forceStatus(id, "ACTIVE");
    send(put(BASE + id + "/media"), owner, items)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    // reorder is a change
    send(
            put(BASE + id + "/media"),
            owner,
            "{\"items\":[{\"mediaId\":\"%s\",\"isCover\":true},{\"mediaId\":\"%s\",\"caption\":\"Hall\"}]}"
                .formatted(b, a))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
    // empty list clears photos
    send(put(BASE + id + "/media"), owner, "{\"items\":[]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.images.length()").value(0));
  }

  // ---------------------------------------------------------------- media rules

  @Test
  void mediaRules() throws Exception {
    Caller owner = user();
    Caller other = user();
    String id = create(owner, "");
    String mine = upload(owner);
    String theirs = upload(other);
    String unknown = Ulid.generate();

    send(put(BASE + id + "/media"), owner, "{\"items\":[{\"mediaId\":\"" + theirs + "\"}]}")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("MEDIA_NOT_OWNED"));
    send(put(BASE + id + "/media"), owner, "{\"items\":[{\"mediaId\":\"" + unknown + "\"}]}")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("MEDIA_NOT_OWNED"));
    send(
            put(BASE + id + "/media"),
            owner,
            "{\"items\":[{\"mediaId\":\"%s\"},{\"mediaId\":\"%s\"}]}".formatted(mine, mine))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("DUPLICATE_MEDIA"));
    String other1 = upload(owner);
    send(
            put(BASE + id + "/media"),
            owner,
            "{\"items\":[{\"mediaId\":\"%s\",\"isCover\":true},{\"mediaId\":\"%s\",\"isCover\":true}]}"
                .formatted(mine, other1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MULTIPLE_COVERS"));
    String thirtyOne =
        IntStream.range(0, 31)
            .mapToObj(i -> "{\"mediaId\":\"" + Ulid.generate() + "\"}")
            .collect(Collectors.joining(",", "{\"items\":[", "]}"));
    send(put(BASE + id + "/media"), owner, thirtyOne).andExpect(status().isBadRequest());
    send(put(BASE + id + "/media"), owner, "{}").andExpect(status().isBadRequest());
    String longCaption = "x".repeat(121);
    send(
            put(BASE + id + "/media"),
            owner,
            "{\"items\":[{\"mediaId\":\"%s\",\"caption\":\"%s\"}]}".formatted(mine, longCaption))
        .andExpect(status().isBadRequest());
    // nothing was attached by the failed calls
    call(get(BASE + id), owner).andExpect(jsonPath("$.images.length()").value(0));
  }

  // ---------------------------------------------------------------- location + area

  /** A test-only city (unique slug) with optional local unit factors and one locality. */
  private String city(boolean active, String bigha, String biswa) {
    String slug = "verify-city-" + CITY_SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, bigha_in_sqft,"
            + " biswa_in_sqft) select ?, id, ?, ?, ?, ?, ? from states where code = 'UP'",
        Ulid.generate(),
        "Verify " + slug,
        slug,
        active,
        bigha == null ? null : new java.math.BigDecimal(bigha),
        biswa == null ? null : new java.math.BigDecimal(biswa));
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    return slug;
  }

  @Test
  void cityAndLocalityRules() throws Exception {
    Caller owner = user();
    String inactive = city(false, null, null);
    send(
            post("/api/v1/properties"),
            owner,
            body("\"citySlug\":\"" + inactive + "\",\"localitySlug\":\"main-market\""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
    send(post("/api/v1/properties"), owner, body("\"citySlug\":\"nowhere\""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
    // Balrampur locality with Lucknow city
    send(post("/api/v1/properties"), owner, body("\"localitySlug\":\"civil-lines\""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("LOCALITY_NOT_FOUND"));
    jdbc.update(
        "update localities set is_active = false where slug = 'main-market' and city_id ="
            + " (select id from cities where slug = ?)",
        inactive);
    String active = city(true, null, null);
    jdbc.update(
        "update localities set is_active = false where slug = 'main-market' and city_id ="
            + " (select id from cities where slug = ?)",
        active);
    send(
            post("/api/v1/properties"),
            owner,
            body("\"citySlug\":\"" + active + "\",\"localitySlug\":\"main-market\""))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("LOCALITY_NOT_FOUND"));
    // Balrampur works (city-aware, data driven)
    send(
            post("/api/v1/properties"),
            owner,
            body(
                "\"citySlug\":\"balrampur\",\"localitySlug\":\"civil-lines\",\"pincode\":\"271201\""))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.city.slug").value("balrampur"))
        .andExpect(jsonPath("$.locality.slug").value("civil-lines"));
  }

  @ParameterizedTest
  @CsvSource({
    "100, SQFT, 100.00",
    "100, SQYD, 900.00",
    "100, SQM, 1076.39",
    "1.5, ACRE, 65340.00",
    "2, BIGHA, 54450.00",
    "3, BISWA, 4083.75"
  })
  void areaIsConvertedForEveryUnit(String value, String unit, String sqft) throws Exception {
    Caller owner = user();
    String slug = city(true, "27225.00", "1361.25");
    JsonNode created =
        read(
            send(
                    post("/api/v1/properties"),
                    owner,
                    body(
                        "\"propertyType\":\"PLOT\",\"amenities\":[],\"citySlug\":\"%s\",\"localitySlug\":\"main-market\",\"area\":{\"value\":%s,\"unit\":\"%s\"}"
                            .formatted(slug, value, unit)))
                .andExpect(status().isCreated()));
    assertThat(created.get("area").get("sqft").decimalValue()).isEqualByComparingTo(sqft);
    assertThat(created.get("area").get("unit").asText()).isEqualTo(unit);
  }

  @ParameterizedTest
  @ValueSource(strings = {"BIGHA", "BISWA"})
  void localUnitWithoutCityFactorIsUnprocessable(String unit) throws Exception {
    Caller owner = user();
    String slug = city(true, null, null);
    send(
            post("/api/v1/properties"),
            owner,
            body(
                "\"citySlug\":\"%s\",\"localitySlug\":\"main-market\",\"area\":{\"value\":1,\"unit\":\"%s\"}"
                    .formatted(slug, unit)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("AREA_UNIT_NOT_SUPPORTED"));
  }

  @ParameterizedTest
  @CsvSource({"1, BIGHA, 8740.00", "1, BISWA, 437.00", "2.5, BIGHA, 21850.00"})
  void seededCitiesConvertBighaAndBiswa(String value, String unit, String sqft) throws Exception {
    // REQ-002 / product owner 2026-12-04: 1 bigha = 20 biswa, 1 biswa = 437 sq ft
    JsonNode created =
        read(
            send(
                    post("/api/v1/properties"),
                    user(),
                    body(
                        "\"propertyType\":\"PLOT\",\"amenities\":[],\"area\":{\"value\":%s,\"unit\":\"%s\"}"
                            .formatted(value, unit)))
                .andExpect(status().isCreated()));
    assertThat(created.get("area").get("sqft").decimalValue()).isEqualByComparingTo(sqft);
  }

  @Test
  void inputValidation() throws Exception {
    Caller owner = user();
    for (String bad :
        List.of(
            "\"title\":\"short\"",
            "\"price\":0",
            "\"pincode\":\"012345\"",
            "\"bedrooms\":21",
            "\"area\":{\"value\":-1,\"unit\":\"SQFT\"}",
            "\"area\":{\"value\":1,\"unit\":\"HECTARE\"}",
            "\"addressLine\":\"" + "a".repeat(301) + "\"",
            "\"latitude\":91")) {
      send(post("/api/v1/properties"), owner, body(bad)).andExpect(status().isBadRequest());
    }
    // the widened address column accepts 300 chars
    send(post("/api/v1/properties"), owner, body("\"addressLine\":\"" + "a".repeat(300) + "\""))
        .andExpect(status().isCreated());
    send(post("/api/v1/properties"), owner, body("\"amenities\":[\"NOT_AN_AMENITY\"]"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVALID_AMENITY"));
  }

  // ---------------------------------------------------------------- my listings + soft delete

  @Test
  void myListingsPagingAndSoftDelete() throws Exception {
    Caller owner = user();
    Caller other = user();
    Caller moderator = user("MODERATOR");
    String keep = create(owner, "");
    String gone = create(owner, "\"title\":\"Listing that will be deleted\"");
    create(other, "");

    call(get("/api/v1/me/properties?size=51"), owner).andExpect(status().isBadRequest());
    call(get("/api/v1/me/properties?size=0"), owner).andExpect(status().isBadRequest());
    call(get("/api/v1/me/properties?page=-1"), owner).andExpect(status().isBadRequest());
    call(get("/api/v1/me/properties?status=BOGUS"), owner).andExpect(status().isBadRequest());
    call(get("/api/v1/me/properties?size=50"), owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(50))
        .andExpect(jsonPath("$.totalItems").value(2));
    call(get("/api/v1/me/properties"), owner).andExpect(jsonPath("$.size").value(20));
    call(get("/api/v1/me/properties?size=1&page=1"), owner)
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.items.length()").value(1));

    forceStatus(gone, "ACTIVE");
    call(delete(BASE + gone), owner).andExpect(status().isNoContent());
    call(get("/api/v1/me/properties"), owner)
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].id").value(keep));
    call(get("/api/v1/me/properties?status=ACTIVE"), owner)
        .andExpect(jsonPath("$.totalItems").value(0));
    for (Caller c : java.util.Arrays.asList(null, owner, moderator)) {
      call(get(BASE + gone), c).andExpect(status().isNotFound());
    }
    int v = 0;
    send(put(BASE + gone), owner, body("\"version\":" + v)).andExpect(status().isNotFound());
    call(post(BASE + gone + "/submit"), owner).andExpect(status().isNotFound());
    send(post(BASE + gone + "/status"), owner, "{\"action\":\"PAUSE\"}")
        .andExpect(status().isNotFound());
    send(put(BASE + gone + "/media"), owner, "{\"items\":[]}").andExpect(status().isNotFound());
    call(delete(BASE + gone), owner).andExpect(status().isNotFound());
  }

  // ---------------------------------------------------------------- contract shape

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
  private static final Set<String> DETAIL_EXTRA =
      Set.of(
          "description",
          "images",
          "amenities",
          "details",
          "poster",
          "rejectionReason",
          "expiresAt",
          "version");
  private static final Set<String> INPUT_FIELDS =
      Set.of(
          "transactionType",
          "propertyType",
          "title",
          "description",
          "citySlug",
          "localitySlug",
          "addressLine",
          "landmark",
          "pincode",
          "latitude",
          "longitude",
          "showExactLocation",
          "price",
          "priceNegotiable",
          "maintenanceMonthly",
          "securityDeposit",
          "area",
          "bedrooms",
          "bathrooms",
          "floorNumber",
          "totalFloors",
          "furnishing",
          "facing",
          "possessionStatus",
          "availableFrom",
          "ownershipType",
          "amenities",
          "attributes",
          "version");

  private static Set<String> names(JsonNode node) {
    return node.propertyNames().stream().collect(Collectors.toSet());
  }

  @Test
  void responsesMatchTheContractSchemas() throws Exception {
    Caller owner = user();
    String id = create(owner, RICH);
    String photo = upload(owner);
    JsonNode d =
        read(
            send(
                    put(BASE + id + "/media"),
                    owner,
                    "{\"items\":[{\"mediaId\":\"" + photo + "\",\"caption\":\"Front\"}]}")
                .andExpect(status().isOk()));

    Set<String> allowed = new java.util.HashSet<>(SUMMARY_FIELDS);
    allowed.addAll(DETAIL_EXTRA);
    assertThat(allowed).containsAll(names(d));
    assertThat(names(d))
        .contains(
            "id",
            "slug",
            "title",
            "transactionType",
            "propertyType",
            "status",
            "price",
            "area",
            "city",
            "locality",
            "coverImageUrl",
            "posterType",
            "isFeatured",
            "images",
            "amenities",
            "details",
            "poster",
            "version",
            "description",
            "bedrooms");
    assertThat(d.get("id").asText()).matches("^[0-9A-HJKMNP-TV-Z]{26}$");
    assertThat(d.get("price").isIntegralNumber()).isTrue();
    assertThat(d.get("bedrooms").isIntegralNumber()).isTrue();
    assertThat(d.get("version").isIntegralNumber()).isTrue();
    assertThat(d.get("isFeatured").isBoolean()).isTrue();
    assertThat(names(d.get("area"))).containsExactlyInAnyOrder("value", "unit", "sqft");
    assertThat(d.get("area").get("value").isNumber()).isTrue();
    assertThat(d.get("area").get("sqft").isNumber()).isTrue();
    assertThat(Set.of("id", "name", "slug", "state")).containsAll(names(d.get("city")));
    assertThat(d.get("city").get("id").asText()).matches("^[0-9A-HJKMNP-TV-Z]{26}$");
    assertThat(Set.of("id", "name", "slug", "pincode")).containsAll(names(d.get("locality")));
    assertThat(d.get("locality").get("id").asText()).matches("^[0-9A-HJKMNP-TV-Z]{26}$");
    JsonNode image = d.get("images").get(0);
    assertThat(Set.of("id", "urls", "width", "height", "isCover", "caption"))
        .containsAll(names(image));
    assertThat(image.get("id").asText()).isEqualTo(photo);
    assertThat(names(image.get("urls"))).containsExactlyInAnyOrder("thumb", "card", "large");
    assertThat(image.get("isCover").asBoolean()).isTrue();
    assertThat(image.get("caption").asText()).isEqualTo("Front");
    JsonNode amenity = d.get("amenities").get(0);
    assertThat(Set.of("code", "label", "category")).containsAll(names(amenity));
    assertThat(INPUT_FIELDS).containsAll(names(d.get("details")));
    assertThat(d.get("details").get("attributes").get("parkingSlots").asInt()).isEqualTo(2);
    assertThat(Set.of("name", "type", "brokerVerified", "agencyName"))
        .containsAll(names(d.get("poster")));
    assertThat(d.get("poster").get("type").asText()).isEqualTo("OWNER");
    // no internal ids or contact data leak
    String raw = d.toString();
    assertThat(raw).doesNotContain("postedByUserId", "phone", "cityId", "localityId", "+91");

    // public view hides the exact address unless showExactLocation
    forceStatus(id, "ACTIVE");
    JsonNode pub = read(call(get(BASE + id), null).andExpect(status().isOk()));
    assertThat(pub.get("details").has("addressLine")).isFalse();
    assertThat(pub.get("details").has("latitude")).isFalse();

    JsonNode page = read(call(get("/api/v1/me/properties"), owner).andExpect(status().isOk()));
    assertThat(names(page))
        .containsExactlyInAnyOrder("items", "page", "size", "totalItems", "totalPages");
    JsonNode s = page.get("items").get(0);
    assertThat(SUMMARY_FIELDS).containsAll(names(s));
    // prefix comes from media.public-base-url (relative "/media/" by default, absolute in local)
    assertThat(s.get("coverImageUrl").asText()).endsWith("/card.jpg");
  }
}
