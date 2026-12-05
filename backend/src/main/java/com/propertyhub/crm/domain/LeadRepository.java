package com.propertyhub.crm.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface LeadRepository extends JpaRepository<Lead, Long> {

  /**
   * The owner's live lead for this phone, row-locked ({@code SELECT ... FOR UPDATE} through
   * uk_leads_owner_active_phone) so enquiries joining one lead are serialised.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select l from Lead l where l.ownerUserId = :ownerUserId and l.activePhone = :phone")
  Optional<Lead> findLiveForUpdate(Long ownerUserId, String phone);
}
