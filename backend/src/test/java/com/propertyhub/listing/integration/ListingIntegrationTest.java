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
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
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
 * REQ-002 flows against MySQL: create → photos → submit, broker verification, limits, re-review.
 */
@Testcontainers(disabledWithoutDocker = true)
class ListingIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_833_300_000L);
  private static final AtomicInteger IMAGE_SIZE = new AtomicInteger(40);

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;

  private record Caller(long id, String bearer) {}

  /** A user created directly in the database (avoids OTP rate limits) with a valid token. */
  private Caller user(String... extraRoles) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Test User', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    for (String role : extraRoles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role);
    }
    List<String> roles = new java.util.ArrayList<>(List.of("USER"));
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

  private static String body(String title, long price, int version) {
    return """
    {"transactionType":"SALE","propertyType":"APARTMENT","title":"%s",
     "description":"Corner flat","citySlug":"lucknow","localitySlug":"gomti-nagar",
     "addressLine":"Vibhuti Khand","pincode":"226010","price":%d,
     "area":{"value":150,"unit":"SQYD"},"bedrooms":2,"amenities":["LIFT","PARKING"],
     "version":%d}
    """
        .formatted(title, price, version);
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

  private JsonNode create(Caller c, String title) throws Exception {
    return read(
        send(post("/api/v1/properties"), c, body(title, 5_000_000L, 0))
            .andExpect(status().isCreated()));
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

  @Test
  void createAttachPhotosAndSubmit() throws Exception {
    Caller owner = user();
    Caller other = user();
    JsonNode draft = create(owner, "2 BHK flat near metro");
    String id = draft.get("id").asText();
    assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
    assertThat(draft.get("posterType").asText()).isEqualTo("OWNER");
    assertThat(draft.get("area").get("sqft").decimalValue()).isEqualByComparingTo("1350");
    assertThat(draft.get("slug").asText()).isEqualTo("2-bhk-flat-near-metro-gomti-nagar");
    assertThat(draft.get("city").get("state").asText()).isEqualTo("Uttar Pradesh");
    assertThat(draft.get("locality").get("slug").asText()).isEqualTo("gomti-nagar");
    assertThat(draft.get("amenities")).hasSize(2);
    assertThat(draft.get("details").get("citySlug").asText()).isEqualTo("lucknow");

    String first = upload(owner);
    String second = upload(owner);
    JsonNode withPhotos =
        read(
            send(
                    put("/api/v1/properties/" + id + "/media"),
                    owner,
                    "{\"items\":[{\"mediaId\":\"%s\"},{\"mediaId\":\"%s\",\"isCover\":true,\"caption\":\"Hall\"}]}"
                        .formatted(first, second))
                .andExpect(status().isOk()));
    assertThat(withPhotos.get("images")).hasSize(2);
    assertThat(withPhotos.get("images").get(0).get("id").asText()).isEqualTo(first);
    assertThat(withPhotos.get("images").get(1).get("isCover").asBoolean()).isTrue();
    assertThat(withPhotos.get("coverImageUrl").asText()).endsWith("/card.jpg");

    // someone else's upload cannot be attached, and others cannot see or touch the draft
    JsonNode otherDraft = create(other, "Another flat for sale");
    send(
            put("/api/v1/properties/" + otherDraft.get("id").asText() + "/media"),
            other,
            "{\"items\":[{\"mediaId\":\"" + first + "\"}]}")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("MEDIA_NOT_OWNED"));
    call(get("/api/v1/properties/" + id), other).andExpect(status().isNotFound());
    call(get("/api/v1/properties/" + id), null).andExpect(status().isNotFound());
    call(post("/api/v1/properties/" + id + "/submit"), other)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));

    call(post("/api/v1/properties/" + id + "/submit"), owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));

    call(get("/api/v1/me/properties?status=PENDING_REVIEW"), owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(1))
        .andExpect(jsonPath("$.items[0].id").value(id))
        .andExpect(jsonPath("$.items[0].coverImageUrl").exists());
    call(get("/api/v1/me/properties?status=ACTIVE"), owner)
        .andExpect(jsonPath("$.totalItems").value(0));
  }

  @Test
  void brokerMustBeVerifiedToPost() throws Exception {
    Caller broker = user("BROKER");
    send(post("/api/v1/properties"), broker, body("Broker flat for sale", 1L, 0))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));
    brokerProfile(broker, "PENDING");
    send(post("/api/v1/properties"), broker, body("Broker flat for sale", 1L, 0))
        .andExpect(status().isForbidden());

    brokerProfile(broker, "VERIFIED");
    JsonNode created = create(broker, "Broker flat for sale");
    assertThat(created.get("posterType").asText()).isEqualTo("BROKER");
    assertThat(created.get("poster").get("brokerVerified").asBoolean()).isTrue();
    // brokers are not limited by the owner free listing limit
    call(post("/api/v1/properties/" + created.get("id").asText() + "/submit"), broker)
        .andExpect(status().isOk());
    JsonNode second = create(broker, "Second broker listing");
    call(post("/api/v1/properties/" + second.get("id").asText() + "/submit"), broker)
        .andExpect(status().isOk());

    brokerProfile(broker, "REJECTED");
    JsonNode third = read(call(get("/api/v1/me/properties"), broker).andExpect(status().isOk()));
    assertThat(third.get("totalItems").asInt()).isEqualTo(2);
  }

  @Test
  void ownerFreeLimitIsCheckedAtSubmit() throws Exception {
    Caller owner = user();
    String first = create(owner, "First owner listing").get("id").asText();
    String second = create(owner, "Second owner listing").get("id").asText();
    call(post("/api/v1/properties/" + first + "/submit"), owner).andExpect(status().isOk());
    call(post("/api/v1/properties/" + second + "/submit"), owner)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"));

    forceStatus(first, "ACTIVE");
    send(post("/api/v1/properties/" + first + "/status"), owner, "{\"action\":\"PAUSE\"}")
        .andExpect(jsonPath("$.status").value("PAUSED"));
    call(post("/api/v1/properties/" + second + "/submit"), owner).andExpect(status().isConflict());

    send(post("/api/v1/properties/" + first + "/status"), owner, "{\"action\":\"MARK_SOLD\"}")
        .andExpect(jsonPath("$.status").value("SOLD"));
    call(post("/api/v1/properties/" + second + "/submit"), owner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));

    call(delete("/api/v1/properties/" + second), owner).andExpect(status().isNoContent());
    call(get("/api/v1/properties/" + second), owner).andExpect(status().isNotFound());
    assertThat(
            jdbc.queryForObject(
                "select deleted_at is not null from properties where public_id = ?",
                Boolean.class,
                second))
        .isTrue();
  }

  @Test
  void liveEditOtherThanPriceGoesBackToReview() throws Exception {
    Caller owner = user();
    String id = create(owner, "Live flat for sale").get("id").asText();
    call(post("/api/v1/properties/" + id + "/submit"), owner).andExpect(status().isOk());
    forceStatus(id, "ACTIVE");
    int version =
        read(call(get("/api/v1/properties/" + id), null).andExpect(status().isOk()))
            .get("version")
            .asInt();

    JsonNode cheaper =
        read(
            send(
                    put("/api/v1/properties/" + id),
                    owner,
                    body("Live flat for sale", 4_500_000L, version))
                .andExpect(status().isOk()));
    assertThat(cheaper.get("status").asText()).isEqualTo("ACTIVE");
    assertThat(cheaper.get("price").asLong()).isEqualTo(4_500_000L);
    int next = cheaper.get("version").asInt();
    assertThat(next).isGreaterThan(version);

    send(put("/api/v1/properties/" + id), owner, body("Live flat for sale", 4_000_000L, version))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

    send(put("/api/v1/properties/" + id), owner, body("Renamed live flat", 4_500_000L, next))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
    call(get("/api/v1/properties/" + id), null).andExpect(status().isNotFound());

    forceStatus(id, "ACTIVE");
    String photo = upload(owner);
    send(
            put("/api/v1/properties/" + id + "/media"),
            owner,
            "{\"items\":[{\"mediaId\":\"" + photo + "\"}]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
  }
}
