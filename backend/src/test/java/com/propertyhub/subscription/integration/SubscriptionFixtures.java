package com.propertyhub.subscription.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.shared.security.AccessTokenIssuer;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.support.AbstractIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Users, a city and listings for the REQ-005 integration tests. */
abstract class SubscriptionFixtures extends AbstractIntegrationTest {

  private static final AtomicLong PHONES = new AtomicLong(9_955_500_000L);
  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate jdbc;
  @Autowired AccessTokenIssuer tokens;

  record Caller(long id, String publicId, String bearer) {}

  /** A user; {@code brokerStatus} null = no broker profile; extra roles e.g. ADMIN. */
  Caller user(String brokerStatus, long cityId, String... extraRoles) {
    String publicId = Ulid.generate();
    jdbc.update(
        "insert into users (public_id, phone, phone_verified_at, full_name, created_at, updated_at)"
            + " values (?, ?, now(6), 'Plan Tester', now(6), now(6))",
        publicId,
        "+91" + PHONES.incrementAndGet());
    long id = jdbc.queryForObject("select id from users where public_id = ?", Long.class, publicId);
    List<String> roles = new ArrayList<>(List.of("USER"));
    if (brokerStatus != null) {
      roles.add("BROKER");
      jdbc.update(
          "insert into broker_profiles (user_id, operating_city_ids, verification_status,"
              + " created_at, updated_at) values (?, ?, ?, now(6), now(6))",
          id,
          "[" + cityId + "]",
          brokerStatus);
    }
    roles.addAll(List.of(extraRoles));
    for (String role : roles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role);
    }
    return new Caller(id, publicId, "Bearer " + tokens.issue(publicId, roles).value());
  }

  /** A fresh active city with locality {@code main-market}; returns {id, slug}. */
  Object[] city() {
    String slug = "plan-city-" + SEQ.incrementAndGet() + "-" + System.nanoTime() % 100_000;
    jdbc.update(
        "insert into cities (public_id, state_id, name, slug, is_active, listing_expiry_days)"
            + " select ?, id, ?, ?, true, 90 from states where code = 'UP'",
        Ulid.generate(),
        "Plan " + slug,
        slug);
    jdbc.update(
        "insert into localities (public_id, city_id, name, slug, pincode, is_active)"
            + " select ?, id, 'Main Market', 'main-market', '226001', true from cities where slug = ?",
        Ulid.generate(),
        slug);
    return new Object[] {
      jdbc.queryForObject("select id from cities where slug = ?", Long.class, slug), slug
    };
  }

  /** A DRAFT listing of {@code poster}. */
  String draft(Caller poster, String citySlug) throws Exception {
    String body =
        """
        {"transactionType":"SALE","propertyType":"APARTMENT","title":"Plan limit test flat",
         "citySlug":"%s","localitySlug":"main-market","price":4500000,
         "area":{"value":1000,"unit":"SQFT"},"bedrooms":2}
        """
            .formatted(citySlug);
    return read(call(post("/api/v1/properties").content(body), poster)
            .andExpect(status().isCreated()))
        .get("id")
        .asText();
  }

  void forceActive(String listingId) {
    jdbc.update(
        "update properties set status = 'ACTIVE', published_at = now(6),"
            + " expires_at = now(6) + interval 90 day where public_id = ?",
        listingId);
  }

  ResultActions call(MockHttpServletRequestBuilder request, Caller c) throws Exception {
    request.contentType(MediaType.APPLICATION_JSON);
    if (c != null) {
      request.header("Authorization", c.bearer());
    }
    return mvc.perform(request);
  }

  JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsString());
  }

  /** IN_APP / SMS rows of a template for a user. */
  List<String> channels(long userId, String template) {
    return jdbc.queryForList(
        "select channel from notifications where user_id = ? and template_code = ?"
            + " order by channel",
        String.class,
        userId,
        template);
  }
}
