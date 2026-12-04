package com.propertyhub.identity.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface BrokerProfileRepository extends JpaRepository<BrokerProfile, Long> {

  /** Row lock for admin decisions (broker_profiles has no version column). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from BrokerProfile b where b.userId = :userId")
  Optional<BrokerProfile> findForUpdate(Long userId);
}
