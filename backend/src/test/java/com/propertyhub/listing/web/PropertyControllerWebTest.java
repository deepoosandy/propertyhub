package com.propertyhub.listing.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.listing.api.ListingSummaryViews.AreaView;
import com.propertyhub.listing.api.ListingSummaryViews.CityView;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ListingService;
import com.propertyhub.listing.application.ListingViews.PosterView;
import com.propertyhub.listing.application.ListingViews.PropertyDetailView;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.StatusAction;
import com.propertyhub.listing.domain.TransactionType;
import com.propertyhub.shared.web.BusinessRuleException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.support.WebSecurityTestConfig;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(PropertyController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class PropertyControllerWebTest {

  private static final String ID = "01JDZ5B8Y3M2K7Q9W4XRT6VN0A";
  private static final String BASE = "/api/v1/properties/" + ID;
  private static final String BODY =
      """
      {"transactionType":"SALE","propertyType":"APARTMENT","title":"2 BHK flat near metro",
       "citySlug":"lucknow","localitySlug":"gomti-nagar","price":5000000,
       "area":{"value":1200,"unit":"SQFT"},"amenities":["LIFT"],"version":0}
      """;
  private static final PropertyDetailView DETAIL =
      new PropertyDetailView(
          ID,
          "2-bhk-flat-near-metro-gomti-nagar",
          "2 BHK flat near metro",
          TransactionType.SALE,
          PropertyType.APARTMENT,
          PropertyStatus.DRAFT,
          5_000_000L,
          new AreaView(new BigDecimal("1200.00"), "SQFT", new BigDecimal("1200.00")),
          2,
          new CityView("C1", "Lucknow", "lucknow", "Uttar Pradesh"),
          null,
          null,
          PosterType.OWNER,
          false,
          null,
          null,
          null,
          List.of(),
          List.of(),
          null,
          new PosterView("Asha", PosterType.OWNER, null, null),
          null,
          null,
          null,
          0,
          null);

  @Autowired private MockMvc mvc;
  @MockitoBean private ListingService listings;

  private static JwtRequestPostProcessor as(String role) {
    return jwt()
        .jwt(j -> j.subject("01USER"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
    return b.contentType(MediaType.APPLICATION_JSON).content(body);
  }

  static Stream<MockHttpServletRequestBuilder> protectedEndpoints() {
    return Stream.of(
        json(post("/api/v1/properties"), BODY),
        json(put(BASE), BODY),
        delete(BASE),
        post(BASE + "/submit"),
        json(post(BASE + "/status"), "{\"action\":\"PAUSE\"}"),
        json(put(BASE + "/media"), "{\"items\":[]}"),
        get("/api/v1/me/properties"));
  }

  @ParameterizedTest
  @MethodSource("protectedEndpoints")
  void anonymousIsUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(request)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    verifyNoInteractions(listings);
  }

  @Test
  void anyAuthenticatedUserCreatesDraft() throws Exception {
    when(listings.create(eq("01USER"), any())).thenReturn(DETAIL);
    mvc.perform(json(post("/api/v1/properties"), BODY).with(as("USER")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(ID))
        .andExpect(jsonPath("$.status").value("DRAFT"))
        .andExpect(jsonPath("$.area.sqft").value(1200.0))
        .andExpect(jsonPath("$.city.state").value("Uttar Pradesh"))
        .andExpect(jsonPath("$.isFeatured").value(false))
        .andExpect(jsonPath("$.poster.type").value("OWNER"))
        .andExpect(jsonPath("$.version").value(0))
        .andExpect(jsonPath("$.featured").doesNotExist());
  }

  @Test
  void unverifiedBrokerIsForbidden() throws Exception {
    when(listings.create(eq("01USER"), any()))
        .thenThrow(new ForbiddenException("BROKER_NOT_VERIFIED", "not verified"));
    mvc.perform(json(post("/api/v1/properties"), BODY).with(as("BROKER")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("BROKER_NOT_VERIFIED"));
  }

  @Test
  void invalidInputIsBadRequest() throws Exception {
    mvc.perform(
            json(
                    post("/api/v1/properties"),
                    "{\"transactionType\":\"SALE\",\"title\":\"short\",\"pincode\":\"012345\"}")
                .with(as("USER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    verifyNoInteractions(listings);
  }

  @Test
  void businessRuleIsUnprocessable() throws Exception {
    when(listings.create(eq("01USER"), any()))
        .thenThrow(new BusinessRuleException("INVALID_AMENITY", "LIFT"));
    mvc.perform(json(post("/api/v1/properties"), BODY).with(as("USER")))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVALID_AMENITY"));
  }

  @Test
  void detailsAreReadableAnonymously() throws Exception {
    when(listings.get(null, Set.of(), ID)).thenReturn(DETAIL);
    mvc.perform(get(BASE)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(ID));
  }

  @Test
  void detailsPassCallerAndRolesWhenAuthenticated() throws Exception {
    when(listings.get("01USER", Set.of("MODERATOR"), ID)).thenReturn(DETAIL);
    mvc.perform(get(BASE).with(as("MODERATOR"))).andExpect(status().isOk());
  }

  @Test
  void hiddenListingIsNotFound() throws Exception {
    when(listings.get(isNull(), any(), eq(ID)))
        .thenThrow(new NotFoundException("LISTING_NOT_FOUND", "Listing not found"));
    mvc.perform(get(BASE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
  }

  @Test
  void malformedIdIsBadRequest() throws Exception {
    mvc.perform(get("/api/v1/properties/not-a-ulid")).andExpect(status().isBadRequest());
    verifyNoInteractions(listings);
  }

  static Stream<MockHttpServletRequestBuilder> posterEndpoints() {
    return Stream.of(
        json(put(BASE), BODY),
        delete(BASE),
        post(BASE + "/submit"),
        json(post(BASE + "/status"), "{\"action\":\"PAUSE\"}"),
        json(put(BASE + "/media"), "{\"items\":[{\"mediaId\":\"M1\"}]}"));
  }

  @ParameterizedTest
  @MethodSource("posterEndpoints")
  void otherUsersListingIsNotFound(MockHttpServletRequestBuilder request) throws Exception {
    NotFoundException notFound = new NotFoundException("LISTING_NOT_FOUND", "Listing not found");
    when(listings.update(any(), any(), any())).thenThrow(notFound);
    org.mockito.Mockito.doThrow(notFound).when(listings).delete(any(), any());
    when(listings.submit(any(), any())).thenThrow(notFound);
    when(listings.changeStatus(any(), any(), any())).thenThrow(notFound);
    when(listings.replacePhotos(any(), any(), any())).thenThrow(notFound);

    mvc.perform(request.with(as("USER")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));
  }

  @Test
  void posterActionsSucceed() throws Exception {
    when(listings.update(eq("01USER"), eq(ID), any())).thenReturn(DETAIL);
    when(listings.submit("01USER", ID)).thenReturn(DETAIL);
    when(listings.changeStatus("01USER", ID, StatusAction.MARK_SOLD)).thenReturn(DETAIL);
    when(listings.replacePhotos(eq("01USER"), eq(ID), any())).thenReturn(DETAIL);

    mvc.perform(json(put(BASE), BODY).with(as("USER"))).andExpect(status().isOk());
    mvc.perform(post(BASE + "/submit").with(as("BROKER"))).andExpect(status().isOk());
    mvc.perform(json(post(BASE + "/status"), "{\"action\":\"MARK_SOLD\"}").with(as("USER")))
        .andExpect(status().isOk());
    mvc.perform(
            json(put(BASE + "/media"), "{\"items\":[{\"mediaId\":\"M1\",\"isCover\":true}]}")
                .with(as("USER")))
        .andExpect(status().isOk());
    mvc.perform(delete(BASE).with(as("USER"))).andExpect(status().isNoContent());
    verify(listings).delete("01USER", ID);
  }

  @Test
  void optimisticLockFailureAtFlushIsVersionConflict() throws Exception {
    when(listings.update(eq("01USER"), eq(ID), any()))
        .thenThrow(
            new org.springframework.orm.ObjectOptimisticLockingFailureException("Property", 1L));
    mvc.perform(json(put(BASE), BODY).with(as("USER")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
  }

  @Test
  void conflictsAreReported() throws Exception {
    when(listings.submit("01USER", ID))
        .thenThrow(new ConflictException("LISTING_LIMIT_REACHED", "limit"));
    mvc.perform(post(BASE + "/submit").with(as("USER")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("LISTING_LIMIT_REACHED"));
  }

  @Test
  void statusActionAndPhotoCountAreValidated() throws Exception {
    mvc.perform(json(post(BASE + "/status"), "{}").with(as("USER")))
        .andExpect(status().isBadRequest());
    String items =
        Stream.iterate(0, i -> i + 1)
            .limit(31)
            .map(i -> "{\"mediaId\":\"M" + i + "\"}")
            .reduce((a, b) -> a + "," + b)
            .orElseThrow();
    mvc.perform(json(put(BASE + "/media"), "{\"items\":[" + items + "]}").with(as("USER")))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(listings);
  }

  @Test
  void myListingsArePagedUpToFifty() throws Exception {
    PropertySummaryView summary =
        new PropertySummaryView(
            ID, "s", "t", "RENT", "SHOP", "ACTIVE", 15000L, null, null, null, null, null, "BROKER",
            true, null, null, 3, false);
    when(listings.myListings("01USER", PropertyStatus.ACTIVE, 1, 50))
        .thenReturn(new PageResponse<>(List.of(summary), 1, 50, 51, 2));

    mvc.perform(get("/api/v1/me/properties?status=ACTIVE&page=1&size=50").with(as("BROKER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(ID))
        .andExpect(jsonPath("$.items[0].isFeatured").value(true))
        .andExpect(jsonPath("$.items[0].isShortlisted").value(false))
        .andExpect(jsonPath("$.totalItems").value(51))
        .andExpect(jsonPath("$.totalPages").value(2));

    mvc.perform(get("/api/v1/me/properties?size=51").with(as("USER")))
        .andExpect(status().isBadRequest());
    verify(listings, org.mockito.Mockito.never()).myListings(any(), any(), anyInt(), eq(51));
  }
}
