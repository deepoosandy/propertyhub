package com.propertyhub.crm.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.crm.application.EnquiryCommand;
import com.propertyhub.crm.application.EnquiryService;
import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * REQ-004 rule 2 against MySQL: an enquiry writes the poster's and buyer's notifications and the
 * listing's enquiry count in its own transaction.
 */
@Testcontainers(disabledWithoutDocker = true)
class EnquiryNotificationIntegrationTest extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_933_300_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired private MockMvc mvc;
  @Autowired private ObjectMapper json;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate tx;
  @Autowired private AccessTokenIssuer tokens;
  @Autowired private EnquiryService enquiryService;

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

  private static String ip() {
    int n = SEQ.incrementAndGet();
    return "10.45." + (n / 250) + "." + (n % 250 + 1);
  }

  private String listing(Caller poster) throws Exception {
    String slug = "crm-notify-city-" + SEQ.incrementAndGet();
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "Notify " + slug,
        slug);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Notify test flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(slug);
    String id =
        read(mvc.perform(
                    post("/api/v1/properties")
                        .header("Authorization", poster.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    jdbc.update(
        "update properties set status = 'ACTIVE', published_at = now(6),"
            + " expires_at = now(6) + interval 90 day where public_id = ?",
        id);
    return id;
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  private int enquiryCount(String listing) {
    return jdbc.queryForObject(
        "select enquiry_count from properties where public_id = ?", Integer.class, listing);
  }

  /** channel/template/recipient/user/target of every row for these users or phones. */
  private List<Map<String, Object>> rows(Caller poster, Caller buyer) {
    return jdbc.queryForList(
        "select channel, template_code, recipient, user_id, status, target_type, target_public_id,"
            + " payload->>'$.buyerName' as buyer_name, payload->>'$.propertyTitle' as title,"
            + " json_length(payload) as payload_keys"
            + " from notifications where user_id in (?, ?) or recipient in (?, ?) order by id",
        poster.id(),
        buyer.id(),
        poster.phone(),
        buyer.phone());
  }

  @Test
  void enquiryAlertsPosterAndBuyerAndCountsTheEnquiry() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String listing = listing(poster);

    String enquiryId =
        read(mvc.perform(
                    post("/api/v1/properties/" + listing + "/enquiries")
                        .header("Authorization", buyer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Asha\",\"message\":\"Is it available?\"}")
                        .with(r -> {
                          r.setRemoteAddr(ip());
                          return r;
                        }))
                .andExpect(status().isCreated()))
            .get("id")
            .asText();
    String leadId =
        jdbc.queryForObject(
            "select public_id from leads where owner_user_id = ?", String.class, poster.id());

    List<Map<String, Object>> rows = rows(poster, buyer);
    assertThat(rows)
        .extracting(r -> r.get("channel") + " " + r.get("template_code"))
        .containsExactly(
            "SMS ENQUIRY_RECEIVED",
            "IN_APP ENQUIRY_RECEIVED",
            "SMS ENQUIRY_CONFIRMATION",
            "IN_APP ENQUIRY_CONFIRMATION");
    assertThat(rows.get(0).get("recipient")).isEqualTo(poster.phone());
    assertThat(((Number) rows.get(1).get("user_id")).longValue()).isEqualTo(poster.id());
    assertThat(rows.get(1).get("target_type")).isEqualTo("LEAD");
    assertThat(rows.get(1).get("target_public_id")).isEqualTo(leadId);
    assertThat(rows.get(2).get("recipient")).isEqualTo(buyer.phone());
    assertThat(((Number) rows.get(3).get("user_id")).longValue()).isEqualTo(buyer.id());
    assertThat(rows.get(3).get("target_type")).isEqualTo("ENQUIRY");
    assertThat(rows.get(3).get("target_public_id")).isEqualTo(enquiryId);
    assertThat(rows)
        .allSatisfy(r -> {
          assertThat(r.get("buyer_name")).isEqualTo("Asha");
          assertThat(r.get("title")).isEqualTo("Notify test flat");
          assertThat(((Number) r.get("payload_keys")).intValue()).isEqualTo(2);
        });
    assertThat(enquiryCount(listing)).isEqualTo(1);

    // The in-app items carry their link target through the API.
    JsonNode posterInbox =
        read(mvc.perform(get("/api/v1/me/notifications").header("Authorization", poster.bearer())))
            .get("items")
            .get(0);
    assertThat(posterInbox.get("type").asText()).isEqualTo("ENQUIRY_RECEIVED");
    assertThat(posterInbox.get("body").asText()).isEqualTo("Asha enquired about Notify test flat");
    assertThat(posterInbox.get("target").get("type").asText()).isEqualTo("LEAD");
    assertThat(posterInbox.get("target").get("publicId").asText()).isEqualTo(leadId);
    JsonNode buyerInbox =
        read(mvc.perform(get("/api/v1/me/notifications").header("Authorization", buyer.bearer())))
            .get("items")
            .get(0);
    assertThat(buyerInbox.get("target").get("type").asText()).isEqualTo("ENQUIRY");
    assertThat(buyerInbox.get("target").get("publicId").asText()).isEqualTo(enquiryId);
  }

  @Test
  void rolledBackEnquiryLeavesNoNotificationsAndNoCount() throws Exception {
    Caller poster = user();
    Caller buyer = user();
    String listing = listing(poster);

    tx.executeWithoutResult(status -> {
      enquiryService.create(
          buyer.publicId(),
          listing,
          new EnquiryCommand("Asha", null, null, null, "Hi", null),
          ip());
      assertThat(rows(poster, buyer)).hasSize(4); // written in this very transaction
      assertThat(enquiryCount(listing)).isEqualTo(1);
      status.setRollbackOnly();
    });

    assertThat(rows(poster, buyer)).isEmpty();
    assertThat(enquiryCount(listing)).isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from enquiries e join properties p on p.id = e.property_id"
                    + " where p.public_id = ?",
                Integer.class,
                listing))
        .isZero();
  }
}
