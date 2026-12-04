package com.propertyhub.location.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.location.domain.City;
import com.propertyhub.location.domain.CityRepository;
import com.propertyhub.location.domain.LocalityCounts;
import com.propertyhub.location.domain.LocalityRepository;
import com.propertyhub.location.domain.State;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.NotFoundException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LocationAdminServiceTest {

  private static final CurrentUser ADMIN = new CurrentUser("01ADMIN", Set.of("ADMIN"));
  private static final CurrentUser BROKER = new CurrentUser("01BROKER", Set.of("BROKER"));

  private final CityRepository cities = mock(CityRepository.class);
  private final LocalityRepository localities = mock(LocalityRepository.class);
  private final LocationAdminService service = new LocationAdminService(cities, localities);

  @Test
  void nonAdminIsForbidden() {
    assertThatThrownBy(() -> service.listCities(BROKER)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.setCityActive(BROKER, "lucknow", false))
        .isInstanceOf(ForbiddenException.class);
    verifyNoInteractions(cities, localities);
  }

  @Test
  void listsCitiesWithGroupedCounts() {
    City lucknow = city(1L, "lucknow");
    City balrampur = city(2L, "balrampur");
    when(cities.findAllForAdmin()).thenReturn(List.of(lucknow, balrampur));
    when(localities.countByCityIds(List.of(1L, 2L)))
        .thenReturn(List.of(new LocalityCounts(1L, 6, 5)));

    List<AdminCityView> views = service.listCities(ADMIN);

    assertThat(views).extracting(AdminCityView::localityCount).containsExactly(6L, 0L);
    assertThat(views).extracting(AdminCityView::activeLocalityCount).containsExactly(5L, 0L);
  }

  @Test
  void unknownCityIsNotFound() {
    when(cities.findAnyBySlug("atlantis")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.setCityActive(ADMIN, "atlantis", true))
        .isInstanceOf(NotFoundException.class)
        .hasFieldOrPropertyWithValue("code", LocationService.CITY_NOT_FOUND);
  }

  @Test
  void unknownLocalityIsNotFound() {
    City lucknow = city(1L, "lucknow");
    when(cities.findAnyBySlug("lucknow")).thenReturn(Optional.of(lucknow));
    when(localities.findByCityIdAndSlug(1L, "nowhere")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.setLocalityActive(ADMIN, "lucknow", "nowhere", true))
        .isInstanceOf(NotFoundException.class)
        .hasFieldOrPropertyWithValue("code", LocationAdminService.LOCALITY_NOT_FOUND);
  }

  @Test
  void deactivatesCityViaDomainMethod() {
    City lucknow = city(1L, "lucknow");
    when(cities.findAnyBySlug("lucknow")).thenReturn(Optional.of(lucknow));
    when(localities.countByCityIds(List.of(1L))).thenReturn(List.of());

    service.setCityActive(ADMIN, "lucknow", false);

    verify(lucknow).deactivate();
  }

  private static City city(Long id, String slug) {
    City c = mock(City.class);
    State s = mock(State.class);
    when(s.getName()).thenReturn("Uttar Pradesh");
    when(c.getId()).thenReturn(id);
    when(c.getSlug()).thenReturn(slug);
    when(c.getState()).thenReturn(s);
    return c;
  }
}
