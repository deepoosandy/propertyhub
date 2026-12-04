package com.propertyhub.location.application;

import com.propertyhub.location.api.CityRef;
import com.propertyhub.location.api.LocalityRef;
import com.propertyhub.location.api.LocationApi;
import com.propertyhub.location.domain.City;
import com.propertyhub.location.domain.CityRepository;
import com.propertyhub.location.domain.Locality;
import com.propertyhub.location.domain.LocalityRepository;
import com.propertyhub.shared.web.NotFoundException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class LocationService implements LocationApi {

  public static final String CITY_NOT_FOUND = "CITY_NOT_FOUND";

  private final CityRepository cities;
  private final LocalityRepository localities;

  public LocationService(CityRepository cities, LocalityRepository localities) {
    this.cities = cities;
    this.localities = localities;
  }

  public List<CityView> listActiveCities() {
    return cities.findAllActive().stream().map(LocationService::toView).toList();
  }

  /** Localities of an active city, optionally filtered by case-insensitive name prefix. */
  public List<LocalityView> listLocalities(String citySlug, String prefix) {
    City city =
        cities
            .findActiveBySlug(citySlug)
            .orElseThrow(() -> new NotFoundException(CITY_NOT_FOUND, "City not found"));
    List<Locality> found =
        prefix == null || prefix.isBlank()
            ? localities.findActiveByCity(city.getId())
            : localities.findActiveByCityAndNameLike(city.getId(), escapeLike(prefix.trim()) + "%");
    return found.stream()
        .map(l -> new LocalityView(l.getPublicId(), l.getName(), l.getSlug(), l.getPincode()))
        .toList();
  }

  @Override
  public Optional<CityRef> findActiveCityBySlug(String slug) {
    return cities.findActiveBySlug(slug).map(LocationService::toRef);
  }

  @Override
  public Optional<Integer> findListingExpiryDays(Long cityId) {
    return cities.findById(cityId).map(City::getListingExpiryDays);
  }

  @Override
  public List<CityRef> findCitiesByIds(Collection<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      return List.of();
    }
    return cities.findByIdIn(ids).stream().map(LocationService::toRef).toList();
  }

  @Override
  public Optional<LocalityRef> findActiveLocality(Long cityId, String slug) {
    return localities
        .findByCityIdAndSlug(cityId, slug)
        .filter(Locality::isActive)
        .map(LocationService::toRef);
  }

  @Override
  public List<LocalityRef> findLocalitiesByIds(Collection<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      return List.of();
    }
    return localities.findByIdIn(ids).stream().map(LocationService::toRef).toList();
  }

  @Override
  public List<Long> findInactiveLocalityIds(Long cityId) {
    return localities.findInactiveIds(cityId);
  }

  static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private static CityView toView(City c) {
    return new CityView(c.getPublicId(), c.getName(), c.getSlug(), c.getState().getName());
  }

  private static CityRef toRef(City c) {
    return new CityRef(
        c.getId(),
        c.getPublicId(),
        c.getSlug(),
        c.getName(),
        c.isActive(),
        c.getState().getName(),
        c.getBighaInSqft(),
        c.getBiswaInSqft());
  }

  private static LocalityRef toRef(Locality l) {
    return new LocalityRef(
        l.getId(),
        l.getPublicId(),
        l.getCityId(),
        l.getSlug(),
        l.getName(),
        l.getPincode(),
        l.isActive());
  }
}
