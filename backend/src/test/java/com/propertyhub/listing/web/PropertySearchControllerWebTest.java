package com.propertyhub.listing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ListingViews.AmenityView;
import com.propertyhub.listing.application.PropertySearchService;
import com.propertyhub.listing.application.SearchQuery;
import com.propertyhub.listing.domain.Furnishing;
import com.propertyhub.listing.domain.PosterType;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.SearchSort;
import com.propertyhub.listing.domain.TransactionType;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.support.WebSecurityTestConfig;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PropertySearchController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class PropertySearchControllerWebTest {

  private static final PropertySummaryView SUMMARY =
      new PropertySummaryView(
          "01JDZ5B8Y3M2K7Q9W4XRT6VN0A",
          "s",
          "t",
          "SALE",
          "APARTMENT",
          "ACTIVE",
          1L,
          null,
          2,
          null,
          null,
          null,
          "OWNER",
          false,
          null,
          null,
          1,
          null);

  @Autowired private MockMvc mvc;
  @MockitoBean private PropertySearchService search;

  @Test
  void anonymousSearchBindsEveryFilterAndOmitsIsShortlisted() throws Exception {
    when(search.search(isNull(), any(), eq(1), eq(10)))
        .thenReturn(new PageResponse<>(List.of(SUMMARY), 1, 10, 11, 2));

    mvc.perform(
            get("/api/v1/properties")
                .param("city", "lucknow")
                .param("localities", "gomti-nagar,hazratganj")
                .param("transactionType", "SALE")
                .param("propertyTypes", "APARTMENT,VILLA")
                .param("minPrice", "100")
                .param("maxPrice", "200")
                .param("bedrooms", "2,3")
                .param("minAreaSqft", "500")
                .param("maxAreaSqft", "1500.5")
                .param("furnishing", "FURNISHED")
                .param("posterType", "BROKER")
                .param("q", "corner flat")
                .param("sort", "PRICE_DESC")
                .param("page", "1")
                .param("size", "10"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(SUMMARY.id()))
        .andExpect(jsonPath("$.items[0].isShortlisted").doesNotExist())
        .andExpect(jsonPath("$.totalItems").value(11));

    ArgumentCaptor<SearchQuery> query = ArgumentCaptor.forClass(SearchQuery.class);
    verify(search).search(isNull(), query.capture(), eq(1), eq(10));
    assertThat(query.getValue())
        .isEqualTo(
            new SearchQuery(
                "lucknow",
                List.of("gomti-nagar", "hazratganj"),
                TransactionType.SALE,
                List.of(PropertyType.APARTMENT, PropertyType.VILLA),
                100L,
                200L,
                List.of(2, 3),
                new BigDecimal("500"),
                new BigDecimal("1500.5"),
                Furnishing.FURNISHED,
                PosterType.BROKER,
                "corner flat",
                SearchSort.PRICE_DESC));
  }

  @Test
  void bearerTokenIdentifiesTheCaller() throws Exception {
    when(search.search(eq("01USER"), any(), anyInt(), anyInt()))
        .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    mvc.perform(
            get("/api/v1/properties?city=lucknow")
                .with(
                    jwt()
                        .jwt(j -> j.subject("01USER"))
                        .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
        .andExpect(status().isOk());
    ArgumentCaptor<SearchQuery> query = ArgumentCaptor.forClass(SearchQuery.class);
    verify(search).search(eq("01USER"), query.capture(), eq(0), eq(20));
    assertThat(query.getValue().sort()).isEqualTo(SearchSort.RELEVANCE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "?city=",
        "?city=lucknow&size=51",
        "?city=lucknow&size=0",
        "?city=lucknow&page=-1",
        "?city=lucknow&sort=CHEAPEST",
        "?city=lucknow&propertyTypes=CASTLE",
        "?city=lucknow&minPrice=-1",
        "?city=lucknow&minAreaSqft=-1",
        "?city=lucknow&bedrooms=21",
        "?city=lucknow&bedrooms=x",
        "?city=lucknow&localities=a,b,c,d,e,f,g,h,i,j,k,l,m,n,o,p,q,r,s,t,u"
      })
  void invalidInputIs400(String query) throws Exception {
    mvc.perform(get("/api/v1/properties" + query))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").exists())
        .andExpect(jsonPath("$.errors[0].code").exists());
    verifyNoInteractions(search);
  }

  @Test
  void missingCityAndBadEnumNameTheField() throws Exception {
    mvc.perform(get("/api/v1/properties"))
        .andExpect(jsonPath("$.errors[0].field").value("city"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mvc.perform(get("/api/v1/properties?city=lucknow&sort=CHEAPEST"))
        .andExpect(jsonPath("$.errors[0].field").value("sort"))
        .andExpect(jsonPath("$.errors[0].code").value("TYPE_MISMATCH"));
  }

  @Test
  void resultWindowIsCappedAtTenThousand() throws Exception {
    when(search.search(any(), any(), anyInt(), anyInt()))
        .thenReturn(new PageResponse<>(List.of(), 500, 20, 0, 0));
    mvc.perform(get("/api/v1/properties?city=lucknow&page=500&size=20")).andExpect(status().isOk());
    mvc.perform(get("/api/v1/properties?city=lucknow&page=201&size=50"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("page"))
        .andExpect(jsonPath("$.errors[0].code").value("MAX_RESULT_WINDOW"));
    mvc.perform(get("/api/v1/properties?city=lucknow&page=2147483647&size=50"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void textLongerThan100Is400() throws Exception {
    mvc.perform(get("/api/v1/properties?city=lucknow&q=" + "a".repeat(101)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    verifyNoInteractions(search);
  }

  @Test
  void unknownCityIs404() throws Exception {
    when(search.search(any(), any(), anyInt(), anyInt()))
        .thenThrow(new NotFoundException("CITY_NOT_FOUND", "City not found"));
    mvc.perform(get("/api/v1/properties?city=atlantis"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CITY_NOT_FOUND"));
  }

  @Test
  void amenitiesArePublicAndCacheable() throws Exception {
    when(search.amenities()).thenReturn(List.of(new AmenityView("LIFT", "Lift", "BUILDING")));
    mvc.perform(get("/api/v1/amenities"))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "max-age=3600, public"))
        .andExpect(jsonPath("$[0].code").value("LIFT"))
        .andExpect(jsonPath("$[0].category").value("BUILDING"));
  }
}
