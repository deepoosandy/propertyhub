package com.propertyhub.listing.domain;

import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Soft-deleted listings ({@code deleted_at} set) are invisible through these queries. */
public interface PropertyRepository extends JpaRepository<Property, Long> {

  Optional<Property> findByPublicIdAndDeletedAtIsNull(String publicId);

  Page<Property> findByPostedByUserIdAndDeletedAtIsNull(Long userId, Pageable pageable);

  Page<Property> findByPostedByUserIdAndStatusAndDeletedAtIsNull(
      Long userId, PropertyStatus status, Pageable pageable);

  long countByPostedByUserIdAndStatusInAndDeletedAtIsNull(
      Long userId, Collection<PropertyStatus> statuses);
}
