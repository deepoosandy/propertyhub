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

  /** Internal ids of the city's inactive localities (listings there are hidden from search). */
  List<Long> findInactiveLocalityIds(Long cityId);

  /**
   * Days an approved listing of this city stays live (REQ-002 rule 5); empty when the city is
   * unknown or has no expiry configured.
   */
  Optional<Integer> findListingExpiryDays(Long cityId);
}
