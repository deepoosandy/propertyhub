package com.propertyhub.location.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.location.domain.CityRepository;
import com.propertyhub.location.domain.LocalityRepository;
import com.propertyhub.shared.web.NotFoundException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LocationServiceTest {

  private final CityRepository cities = mock(CityRepository.class);
  private final LocalityRepository localities = mock(LocalityRepository.class);
  private final LocationService service = new LocationService(cities, localities);

  @Test
  void escapesLikeWildcards() {
    assertThat(LocationService.escapeLike("50%_off\\")).isEqualTo("50\\%\\_off\\\\");
  }

  @Test
  void unknownCityIsNotFound() {
    when(cities.findActiveBySlug("atlantis")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.listLocalities("atlantis", null))
        .isInstanceOf(NotFoundException.class)
        .hasFieldOrPropertyWithValue("code", LocationService.CITY_NOT_FOUND);
  }

  @Test
  void emptyIdLookupSkipsTheDatabase() {
    assertThat(service.findCitiesByIds(List.of())).isEmpty();
    verifyNoInteractions(cities);
  }

  @Test
  void listsActiveCities() {
    when(cities.findAllActive()).thenReturn(List.of());
    assertThat(service.listActiveCities()).isEmpty();
    verify(cities).findAllActive();
  }
}
