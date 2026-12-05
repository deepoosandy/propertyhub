package com.propertyhub.crm.domain;

import java.time.Instant;
import java.util.List;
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

  /** Enquiries joined to a lead, newest first. */
  List<Enquiry> findByLeadIdOrderByCreatedAtDescIdDesc(Long leadId, Pageable limit);

  /** Listings this lead enquired about (index of fk_enquiries_lead). */
  @Query("select distinct e.propertyId from Enquiry e where e.leadId = :leadId")
  List<Long> findPropertyIdsByLeadId(Long leadId);
}
