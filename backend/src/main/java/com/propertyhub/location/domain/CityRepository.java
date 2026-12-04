package com.propertyhub.location.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CityRepository extends JpaRepository<City, Long> {

  @Query(
      "select c from City c join fetch c.state where c.active = true"
          + " order by c.sortOrder, c.name")
  List<City> findAllActive();

  @Query("select c from City c join fetch c.state where c.slug = :slug and c.active = true")
  Optional<City> findActiveBySlug(String slug);

  /** Admin view: active and inactive. */
  @Query("select c from City c join fetch c.state order by c.sortOrder, c.name")
  List<City> findAllForAdmin();

  /** Admin lookup regardless of the active flag. */
  @Query("select c from City c join fetch c.state where c.slug = :slug")
  Optional<City> findAnyBySlug(String slug);

  @Query("select c from City c join fetch c.state where c.id in :ids")
  List<City> findByIdIn(Collection<Long> ids);
}
