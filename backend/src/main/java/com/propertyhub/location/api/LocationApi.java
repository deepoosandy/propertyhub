package com.propertyhub.location.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Public facade of the location module for other modules. */
public interface LocationApi {

  Optional<CityRef> findActiveCityBySlug(String slug);

  /** Cities by internal id (any status), in no particular order. */
  List<CityRef> findCitiesByIds(Collection<Long> ids);

  /** Active locality with this slug in the given city; empty otherwise. */
  Optional<LocalityRef> findActiveLocality(Long cityId, String slug);

  /** Localities by internal id (any status), in no particular order. */
  List<LocalityRef> findLocalitiesByIds(Collection<Long> ids);
}
