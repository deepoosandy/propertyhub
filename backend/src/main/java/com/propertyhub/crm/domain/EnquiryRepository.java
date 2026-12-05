package com.propertyhub.crm.domain;

import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EnquiryRepository extends JpaRepository<Enquiry, Long> {

  /**
   * 24 h rule (ix_enquiries_property_phone_created): latest enquiry after {@code since}, or null.
   */
  @Query(
      "select max(e.createdAt) from Enquiry e where e.propertyId = :propertyId"
          + " and e.buyerPhone = :phone and e.createdAt > :since")
  Instant findLatestSince(Long propertyId, String phone, Instant since);

  /** Poster inbox (ix_enquiries_poster_created). */
  Page<Enquiry> findByPosterUserId(Long posterUserId, Pageable pageable);

  /** Buyer history (ix_enquiries_buyer_created). */
  Page<Enquiry> findByBuyerUserId(Long buyerUserId, Pageable pageable);
}
