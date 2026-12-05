package com.propertyhub.location.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LocalityRepository extends JpaRepository<Locality, Long> {

  @Query(
      "select l from Locality l where l.cityId = :cityId and l.active = true" + " order by l.name")
  List<Locality> findActiveByCity(Long cityId);

  /** {@code pattern} is an escaped LIKE prefix pattern ({@code \} escapes). */
  @Query(
      "select l from Locality l where l.cityId = :cityId and l.active = true"
          + " and l.name like :pattern escape '\\' order by l.name")
  List<Locality> findActiveByCityAndNameLike(Long cityId, String pattern);

  /** Admin view: active and inactive. */
  List<Locality> findByCityIdOrderByName(Long cityId);

  Optional<Locality> findByCityIdAndSlug(Long cityId, String slug);

  List<Locality> findByIdIn(Collection<Long> ids);

  /** Ids of a city's inactive localities (ix_localities_city_name prefix). */
  @Query("select l.id from Locality l where l.cityId = :cityId and l.active = false")
  List<Long> findInactiveIds(Long cityId);

  /** One grouped query for total/active locality counts per city. */
  @Query(
      "select new com.propertyhub.location.domain.LocalityCounts(l.cityId, count(l),"
          + " sum(case when l.active = true then 1L else 0L end))"
          + " from Locality l where l.cityId in :cityIds group by l.cityId")
  List<LocalityCounts> countByCityIds(Collection<Long> cityIds);
}
