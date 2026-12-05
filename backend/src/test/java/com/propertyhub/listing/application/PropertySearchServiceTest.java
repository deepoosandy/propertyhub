package com.propertyhub.listing.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.listing.domain.Amenity;
import com.propertyhub.listing.domain.AmenityRepository;
import com.propertyhub.listing.domain.PropertyRepository;
import com.propertyhub.listing.domain.PropertySearchPort;
import com.propertyhub.listing.domain.PropertySearchPort.SearchResult;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.SearchCriteria;
import com.propertyhub.listing.domain.SearchSort;
import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocalityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.shared.web.ApiException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class PropertySearchServiceTest {

  private static final CityRef LUCKNOW =
      new CityRef(1L, "C1", "lucknow", "Lucknow", true, "Uttar Pradesh", null, null);

  private final PropertySearchPort port = mock(PropertySearchPort.class);
  private final PropertyRepository properties = mock(PropertyRepository.class);
  private final AmenityRepository amenities = mock(AmenityRepository.class);
  private final LocationApi location = mock(LocationApi.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final ListingViewAssembler views = mock(ListingViewAssembler.class);
  private final PropertySearchService service =
      new PropertySearchService(port, properties, amenities, location, identity, views);

  private static SearchQuery query(String city, List<String> localities, String q) {
    return new SearchQuery(
        city,
        localities,
        null,
        List.of(PropertyType.APARTMENT),
        null,
        null,
        List.of(2, 3),
        null,
        null,
        null,
        null,
        q,
        SearchSort.NEWEST);
  }

  @Test
  void sanitiseDropsOperatorsAndPunctuation() {
    assertThat(PropertySearchService.sanitise("+corner -flat \"near\" metro*"))
        .isEqualTo("corner flat near metro");
    assertThat(PropertySearchService.sanitise("गोमती नगर")).isEqualTo("गोमती नगर");
    assertThat(PropertySearchService.sanitise(" *** ")).isNull();
    assertThat(PropertySearchService.sanitise(null)).isNull();
  }

  @Test
  void unknownOrInactiveCityIs404() {
    when(location.findActiveCityBySlug("nowhere")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.search(null, query("nowhere", null, null), 0, 20))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
              assertThat(e.getCode()).isEqualTo("CITY_NOT_FOUND");
            });
  }

  @Test
  void invertedRangesAre400() {
    SearchQuery price =
        new SearchQuery(
            "lucknow", null, null, null, 10L, 5L, null, null, null, null, null, null, null);
    SearchQuery area =
        new SearchQuery(
            "lucknow",
            null,
            null,
            null,
            null,
            null,
            null,
            new BigDecimal("900"),
            new BigDecimal("800"),
            null,
            null,
            null,
            null);
    for (SearchQuery q : List.of(price, area)) {
      assertThatThrownBy(() -> service.search(null, q, 0, 20))
          .isInstanceOfSatisfying(
              ApiException.class,
              e -> {
                assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                assertThat(e.getCode()).isEqualTo("INVALID_RANGE");
              });
    }
    verifyNoInteractions(location, port);
  }

  @Test
  void unknownLocalitiesMatchNothingWithoutQuerying() {
    when(location.findActiveCityBySlug("lucknow")).thenReturn(Optional.of(LUCKNOW));
    when(location.findActiveLocality(1L, "atlantis")).thenReturn(Optional.empty());
    var page = service.search(null, query("lucknow", List.of("atlantis"), null), 0, 20);
    assertThat(page.items()).isEmpty();
    assertThat(page.totalItems()).isZero();
    verifyNoInteractions(port);
  }

  @Test
  void resolvesFiltersAndMarksShortlistForAuthenticatedCaller() {
    when(location.findActiveCityBySlug("lucknow")).thenReturn(Optional.of(LUCKNOW));
    when(location.findActiveLocality(1L, "gomti-nagar"))
        .thenReturn(
            Optional.of(new LocalityRef(10L, "L1", 1L, "gomti-nagar", "Gomti", null, true)));
    when(location.findActiveLocality(1L, "atlantis")).thenReturn(Optional.empty());
    when(port.search(any(), anyInt(), anyInt())).thenReturn(new SearchResult(List.of(), 41));
    when(identity.findActiveUserId("01USER")).thenReturn(Optional.of(7L));

    var page =
        service.search(
            "01USER", query("lucknow", List.of("gomti-nagar", "atlantis"), "corner+flat"), 2, 20);

    ArgumentCaptor<SearchCriteria> criteria = ArgumentCaptor.forClass(SearchCriteria.class);
    verify(port).search(criteria.capture(), eq(2), eq(20));
    assertThat(criteria.getValue().cityId()).isEqualTo(1L);
    assertThat(criteria.getValue().localityIds()).containsExactly(10L);
    assertThat(criteria.getValue().hiddenLocalityIds()).isEmpty();
    verify(location, never()).findInactiveLocalityIds(any());
    assertThat(criteria.getValue().bedrooms()).isEqualTo(Set.of(2, 3));
    assertThat(criteria.getValue().text()).isEqualTo("corner flat");
    assertThat(criteria.getValue().sort()).isEqualTo(SearchSort.NEWEST);
    verify(views).summaries(List.of(), 7L);
    assertThat(page.totalItems()).isEqualTo(41);
    assertThat(page.totalPages()).isEqualTo(3);
  }

  @Test
  void anonymousCallerGetsNoShortlistFlagAndInactiveLocalitiesAreHidden() {
    when(location.findActiveCityBySlug("lucknow")).thenReturn(Optional.of(LUCKNOW));
    when(location.findInactiveLocalityIds(1L)).thenReturn(List.of(9L));
    when(port.search(any(), anyInt(), anyInt())).thenReturn(new SearchResult(List.of(), 0));
    service.search(null, query("lucknow", null, null), 0, 20);
    ArgumentCaptor<SearchCriteria> criteria = ArgumentCaptor.forClass(SearchCriteria.class);
    verify(port).search(criteria.capture(), eq(0), eq(20));
    assertThat(criteria.getValue().hiddenLocalityIds()).containsExactly(9L);
    verify(views).summaries(List.of(), null);
    verifyNoInteractions(identity);
  }

  @Test
  void amenitiesByCategoryThenLabelNullCategoryLast() {
    when(amenities.findAll())
        .thenReturn(
            List.of(
                new Amenity(1L, "Z", "Zeta", null, null),
                new Amenity(2L, "LIFT", "Lift", "BUILDING", null),
                new Amenity(3L, "GYM", "Gym", "LIFESTYLE", null),
                new Amenity(4L, "CLUB", "Club house", "BUILDING", null)));
    assertThat(service.amenities())
        .extracting(ListingViews.AmenityView::code)
        .containsExactly("CLUB", "LIFT", "GYM", "Z");
  }
}
