package com.propertyhub.listing.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AmenityRepository extends JpaRepository<Amenity, Long> {

  List<Amenity> findByCodeIn(Collection<String> codes);

  List<Amenity> findByIdIn(Collection<Long> ids);
}
