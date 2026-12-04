package com.propertyhub.location.application;

import com.propertyhub.location.domain.City;
import com.propertyhub.location.domain.CityRepository;
import com.propertyhub.location.domain.Locality;
import com.propertyhub.location.domain.LocalityCounts;
import com.propertyhub.location.domain.LocalityRepository;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ForbiddenException;
import com.propertyhub.shared.web.NotFoundException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** ADMIN-only management of cities and localities (active and inactive). */
@Service
@Transactional(readOnly = true)
public class LocationAdminService {

  public static final String LOCALITY_NOT_FOUND = "LOCALITY_NOT_FOUND";
  static final String ADMIN = "ADMIN";

  private final CityRepository cities;
  private final LocalityRepository localities;

  public LocationAdminService(CityRepository cities, LocalityRepository localities) {
    this.cities = cities;
    this.localities = localities;
  }

  public List<AdminCityView> listCities(CurrentUser caller) {
    requireAdmin(caller);
    List<City> all = cities.findAllForAdmin();
    if (all.isEmpty()) {
      return List.of();
    }
    Map<Long, LocalityCounts> counts =
        localities.countByCityIds(all.stream().map(City::getId).toList()).stream()
            .collect(Collectors.toMap(LocalityCounts::cityId, Function.identity()));
    return all.stream().map(c -> toView(c, counts.get(c.getId()))).toList();
  }

  @Transactional
  public AdminCityView setCityActive(CurrentUser caller, String citySlug, boolean active) {
    requireAdmin(caller);
    City city = findCity(citySlug);
    if (active) {
      city.activate();
    } else {
      city.deactivate();
    }
    LocalityCounts counts =
        localities.countByCityIds(List.of(city.getId())).stream().findFirst().orElse(null);
    return toView(city, counts);
  }

  public List<AdminLocalityView> listLocalities(CurrentUser caller, String citySlug) {
    requireAdmin(caller);
    City city = findCity(citySlug);
    return localities.findByCityIdOrderByName(city.getId()).stream()
        .map(LocationAdminService::toView)
        .toList();
  }

  /** Allowed even when the city itself is inactive. */
  @Transactional
  public AdminLocalityView setLocalityActive(
      CurrentUser caller, String citySlug, String localitySlug, boolean active) {
    requireAdmin(caller);
    City city = findCity(citySlug);
    Locality locality =
        localities
            .findByCityIdAndSlug(city.getId(), localitySlug)
            .orElseThrow(() -> new NotFoundException(LOCALITY_NOT_FOUND, "Locality not found"));
    if (active) {
      locality.activate();
    } else {
      locality.deactivate();
    }
    return toView(locality);
  }

  private City findCity(String slug) {
    return cities
        .findAnyBySlug(slug)
        .orElseThrow(() -> new NotFoundException(LocationService.CITY_NOT_FOUND, "City not found"));
  }

  private static void requireAdmin(CurrentUser caller) {
    if (caller == null || !caller.hasRole(ADMIN)) {
      throw new ForbiddenException("FORBIDDEN", "Not allowed");
    }
  }

  private static AdminCityView toView(City c, LocalityCounts counts) {
    return new AdminCityView(
        c.getPublicId(),
        c.getName(),
        c.getSlug(),
        c.getState().getName(),
        c.isActive(),
        counts == null ? 0 : counts.total(),
        counts == null ? 0 : counts.active());
  }

  private static AdminLocalityView toView(Locality l) {
    return new AdminLocalityView(
        l.getPublicId(), l.getName(), l.getSlug(), l.getPincode(), l.isActive());
  }
}
