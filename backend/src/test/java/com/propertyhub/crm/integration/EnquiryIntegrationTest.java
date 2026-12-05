package com.propertyhub.crm.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.EnquiryCommand;
import com.propertyhub.crm.application.EnquiryService;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.support.AbstractIntegrationTest;
import com.propertyhub.support.IntegrationTestConfig.CapturingOtpSender;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** REQ-003 enquiries against MySQL: enquiry → lead upsert, 24 h rule, OTP, inbox/sent, races. */
@Testcontainers(disabledWithoutDocker = true)
class EnquiryIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_888_800_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private CapturingOtpSender otpSender;
  @Autowired private EnquiryService enquiryService;
  @Autowired private EntityManagerFactory emf;

  private record Caller(long id, String publicId, String phone, String bearer) {}

  private Caller user() {
    String publicId = Ulid.generate();
    String phone = "+91" + PHONES.incrementAndGet();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Profile Name', now(6), now(6))",
        publicId,
        phone);
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    jdbc.update("insert into user_roles (user_id, role) values (?, 'USER')", id);
    return new Caller(
        id, publicId, phone, "Bearer " + tokens.issue(publicId, List.of("USER")).value());
  }

  /** Fresh IP per call so the per-IP limits of other tests never interfere. */
  private static String ip() {
    int n = SEQ.incrementAndGet();
    return "10.44." + (n / 250) + "." + (n % 250 + 1);
  }

  private String city() {
    String slug = "crm-city-" + SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "Crm " + slug,
        slug);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    return slug;
  }

  private String listing(Caller poster, boolean active) throws Exception {
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Enquiry test flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(city());
    String id =
        read(mvc.perform(
                    post("/api/v1/properties")
                        .header("Authorization", poster.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    if (active) {
      jdbc.update(
          "update properties set status = 'ACTIVE', published_at = now(6),"
              + " expires_at = now(6) + interval 90 day where public_id = ?",
          id);
    }
    return id;
  }

  private long propertyId(String publicId) {
    return jdbc.queryForObject(
        "select id from properties where public_id = ?", Long.class, publicId);
  }

  private ResultActions enquire(String listing, Caller buyer, String body) throws Exception {
    var request =
        post("/api/v1/properties/" + listing + "/enquiries")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
            .with(r -> {
              r.setRemoteAddr(ip());
              return r;
            });
    if (buyer != null) {
      request.header("Authorization", buyer.bearer());
    }
    return mvc.perform(request);
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private String requestEnquiryOtp(String phone) throws Exception {
    String challenge =
        read(mvc.perform(
                    post("/api/v1/auth/otp/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"ENQUIRY\"}")
                        .with(r -> {
                          r.setRemoteAddr(ip());
                          return r;
                        }))
                .andExpect(status().isAccepted()))
            .get("challengeId")
            .asText();
    return challenge;
  }

  private String cityOf(String listing) {
    return jdbc.queryForObject(
        "select city_id from properties where public_id = ?", String.class, listing);
  }

  @Test
  void signedInBuyerWithUnverifiedPhoneIsRejected() throws Exception {
    Caller buyer = user();
    jdbc.update("update users set phone_verified_at = null where id = ?", buyer.id());
    enquire(listing(user(), true), buyer, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PHONE_NOT_VERIFIED"));
  }

  private Map<String, Object> leadOf(long ownerId, String phone) {
    return jdbc.queryForMap(
        "select * from leads where owner_user_id = ? and active_phone = ?", ownerId, phone);
  }

  @Test
  void signedInEnquiriesUpsertOneLeadPerPosterAndPhone() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster, true);
    String b = listing(poster, true);

    JsonNode created =
        read(
            enquire(a, buyer, "{\"message\":\"Is it available?\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.property.id").value(a))
                .andExpect(jsonPath("$.buyerName").value("Profile Name"))
                .andExpect(jsonPath("$.buyerPhone").doesNotExist())
                .andExpect(jsonPath("$.channel").value("FORM")));
    Map<String, Object> enquiry =
        jdbc.queryForMap("select * from enquiries where public_id = ?", created.get("id").asText());
    Map<String, Object> lead = leadOf(poster.id(), buyer.phone());
    assertThat(enquiry.get("lead_id").toString()).isEqualTo(lead.get("id").toString());
    assertThat(((Number) enquiry.get("buyer_user_id")).longValue()).isEqualTo(buyer.id());
    assertThat(enquiry.get("buyer_phone")).isEqualTo(buyer.phone());
    assertThat(lead.get("source")).isEqualTo("ENQUIRY");
    assertThat(lead.get("stage")).isEqualTo("NEW");
    assertThat(lead.get("contact_name")).isEqualTo("Profile Name");
    // lead city = first enquiry's listing city (each test listing has its own city)
    assertThat(lead.get("city_id").toString()).isEqualTo(cityOf(a));
    assertThat(
            jdbc.queryForMap(
                "select type, body from lead_activities where lead_id = ?", lead.get("id")))
        .containsEntry("type", "NOTE")
        .containsEntry("body", "Is it available?");

    enquire(b, buyer, "{\"channel\":\"CALL_CLICK\"}").andExpect(status().isCreated());
    Map<String, Object> same = leadOf(poster.id(), buyer.phone());
    assertThat(same.get("id").toString()).isEqualTo(lead.get("id").toString());
    // b is in another city: the lead keeps its first city
    assertThat(cityOf(b)).isNotEqualTo(cityOf(a));
    assertThat(same.get("city_id").toString()).isEqualTo(cityOf(a));
    assertThat(json.readTree(same.get("interested_property_ids").toString()).toString())
        .isEqualTo("[" + propertyId(a) + "," + propertyId(b) + "]");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from lead_activities where lead_id = ?",
                Long.class,
                lead.get("id")))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from leads where owner_user_id = ?", Long.class, poster.id()))
        .isEqualTo(1);
  }

  @Test
  void samePhoneAndListingOncePerDay() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String a = listing(poster, true);
    enquire(a, buyer, "{}").andExpect(status().isCreated());

    enquire(a, buyer, "{}")
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("ENQUIRY_TOO_SOON"));

    jdbc.update(
        "update enquiries set created_at = created_at - interval 25 hour where property_id = ?",
        propertyId(a));
    enquire(a, buyer, "{}").andExpect(status().isCreated());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from enquiries where property_id = ?", Long.class, propertyId(a)))
        .isEqualTo(2);
  }

  @Test
  void anonymousBuyerNeedsAValidEnquiryOtp() throws Exception {
    Caller poster = user();
    String a = listing(poster, true);
    String phone = "+91" + PHONES.incrementAndGet();
    String challenge = requestEnquiryOtp(phone);
    String code = otpSender.lastCode(phone);
    String wrong = code.equals("000000") ? "111111" : "000000";

    enquire(
            a,
            null,
            "{\"phone\":\"%s\",\"otpChallengeId\":\"%s\",\"otpCode\":\"%s\"}"
                .formatted(phone, challenge, wrong))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    // the failed attempt is committed although the enquiry failed
    assertThat(
            jdbc.queryForObject(
                "select attempts from otp_challenges where public_id = ?",
                Integer.class,
                challenge))
        .isEqualTo(1);

    enquire(
            a,
            null,
            "{\"name\":\"Anon Buyer\",\"phone\":\"%s\",\"otpChallengeId\":\"%s\",\"otpCode\":\"%s\"}"
                .formatted(phone.substring(3), challenge, code))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.buyerName").value("Anon Buyer"));
    Map<String, Object> lead = leadOf(poster.id(), phone);
    assertThat(lead.get("contact_name")).isEqualTo("Anon Buyer");
    assertThat(
            jdbc.queryForObject(
                "select buyer_user_id from enquiries where lead_id = ?",
                Long.class,
                lead.get("id")))
        .isNull();

    // the challenge is consumed
    enquire(
            listing(poster, true),
            null,
            "{\"phone\":\"%s\",\"otpChallengeId\":\"%s\",\"otpCode\":\"%s\"}"
                .formatted(phone, challenge, code))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    enquire(a, null, "{\"phone\":\"%s\"}".formatted(phone))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OTP_REQUIRED"));
  }

  @Test
  void onlyActiveListingsOfOthersCanBeEnquired() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String draft = listing(poster, false);
    enquire(draft, buyer, "{}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
    enquire(Ulid.generate(), buyer, "{}").andExpect(status().isNotFound());

    String own = listing(poster, true);
    enquire(own, poster, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("OWN_LISTING_ENQUIRY"));
    assertThat(
            jdbc.queryForObject(
                "select count(*) from leads where owner_user_id = ?", Long.class, poster.id()))
        .isZero();
  }

  @Test
  void concurrentEnquiriesFromOnePhoneCreateOneLead() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    List<String> listings = List.of(listing(poster, true), listing(poster, true));
    String same = listing(poster, true);

    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      // two listings of one poster at once → both succeed, one lead with both listings
      List<Object> results = race(pool, listings.get(0), listings.get(1), buyer);
      assertThat(results).allMatch(r -> r.equals("OK"));
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from leads where owner_user_id = ?", Long.class, poster.id()))
          .isEqualTo(1);
      Map<String, Object> lead = leadOf(poster.id(), buyer.phone());
      assertThat(lead.get("interested_property_ids").toString())
          .contains(String.valueOf(propertyId(listings.get(0))))
          .contains(String.valueOf(propertyId(listings.get(1))));

      // the same listing twice at once → exactly one enquiry
      List<Object> sameResults = race(pool, same, same, buyer);
      assertThat(sameResults).containsExactlyInAnyOrder("OK", "ENQUIRY_TOO_SOON");
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from enquiries where property_id = ?",
                  Long.class,
                  propertyId(same)))
          .isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }
  }

  private List<Object> race(ExecutorService pool, String first, String second, Caller buyer)
      throws Exception {
    CyclicBarrier start = new CyclicBarrier(2);
    List<Future<Object>> futures = new ArrayList<>();
    for (String listing : List.of(first, second)) {
      Callable<Object> task =
          () -> {
            start.await();
            try {
              enquiryService.create(
                  buyer.publicId(),
                  listing,
                  new EnquiryCommand(null, null, null, null, "race", null),
                  ip());
              return "OK";
            } catch (ApiException e) {
              return e.getCode();
            }
          };
      futures.add(pool.submit(task));
    }
    List<Object> results = new ArrayList<>();
    for (Future<Object> f : futures) {
      results.add(f.get());
    }
    return results;
  }

  @Test
  void inboxAndSentArePagedAndIsolatedPerUser() throws Exception {
    Caller poster = user();
    Caller otherPoster = user();
    Caller buyer = user();
    Caller otherBuyer = user();
    String a = listing(poster, true);
    String b = listing(poster, true);
    String c = listing(otherPoster, true);
    enquire(a, buyer, "{\"message\":\"first\"}").andExpect(status().isCreated());
    enquire(b, buyer, "{\"message\":\"second\"}").andExpect(status().isCreated());
    enquire(a, otherBuyer, "{\"message\":\"third\"}").andExpect(status().isCreated());
    enquire(c, buyer, "{\"message\":\"elsewhere\"}").andExpect(status().isCreated());

    mvc.perform(
            get("/api/v1/me/enquiries/received?page=0&size=2")
                .header("Authorization", poster.bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(3))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].message").value("third"))
        .andExpect(jsonPath("$.items[0].buyerPhone").value(otherBuyer.phone()))
        .andExpect(jsonPath("$.items[0].property.id").value(a))
        .andExpect(jsonPath("$.items[0].property.city.slug").exists());
    mvc.perform(
            get("/api/v1/me/enquiries/received?page=1&size=2")
                .header("Authorization", poster.bearer()))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].message").value("first"));
    mvc.perform(get("/api/v1/me/enquiries/received").header("Authorization", buyer.bearer()))
        .andExpect(jsonPath("$.totalItems").value(0));

    mvc.perform(get("/api/v1/me/enquiries/sent").header("Authorization", buyer.bearer()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalItems").value(3))
        .andExpect(jsonPath("$.items[0].message").value("elsewhere"))
        .andExpect(jsonPath("$.items[0].buyerPhone").doesNotExist());
    mvc.perform(get("/api/v1/me/enquiries/sent").header("Authorization", otherBuyer.bearer()))
        .andExpect(jsonPath("$.totalItems").value(1));
    mvc.perform(get("/api/v1/me/enquiries/sent").header("Authorization", poster.bearer()))
        .andExpect(jsonPath("$.totalItems").value(0));
  }

  @Test
  void inboxStatementCountDoesNotGrowWithPageSize() throws Exception {
    Caller few = user();
    Caller many = user();
    Caller buyer = user();
    enquire(withPhoto(listing(few, true)), buyer, "{}").andExpect(status().isCreated());
    for (int i = 0; i < 5; i++) {
      enquire(withPhoto(listing(many, true)), buyer, "{}").andExpect(status().isCreated());
    }
    Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
    stats.setStatisticsEnabled(true);
    try {
      stats.clear();
      assertThat(enquiryService.received(few.publicId(), 0, 20).items()).hasSize(1);
      long forOne = stats.getPrepareStatementCount();
      stats.clear();
      assertThat(enquiryService.received(many.publicId(), 0, 20).items()).hasSize(5);
      long forFive = stats.getPrepareStatementCount();
      assertThat(forFive).isEqualTo(forOne);
      stats.clear();
      assertThat(enquiryService.sent(buyer.publicId(), 0, 20).items()).hasSize(6);
      // the buyer's list skips the poster-only lead id lookup
      assertThat(stats.getPrepareStatementCount()).isEqualTo(forOne - 1);
    } finally {
      stats.setStatisticsEnabled(false);
    }
  }

  private String withPhoto(String publicId) {
    long id = propertyId(publicId);
    jdbc.update(
        "insert into property_media (property_id, media_asset_id, sort_order, is_cover)"
            + " values (?, ?, 0, true)",
        id,
        800_000L + id);
    return publicId;
  }
}
