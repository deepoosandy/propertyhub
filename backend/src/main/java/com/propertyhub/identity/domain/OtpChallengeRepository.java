package com.propertyhub.identity.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, Long> {

  Optional<OtpChallenge> findTopByPhoneOrderByCreatedAtDesc(String phone);

  /** Row lock so concurrent verifications count attempts correctly. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from OtpChallenge c where c.publicId = :publicId")
  Optional<OtpChallenge> findByPublicIdForUpdate(String publicId);
}
