package com.propertyhub.identity.api;

import java.time.Instant;
import java.util.Optional;

/** Public facade of the identity module for other modules. */
public interface IdentityApi {

  /** Internal id of the ACTIVE user with this public id (JWT subject); empty otherwise. */
  Optional<Long> findActiveUserId(String publicId);

  /** User (any status) with current roles and broker verification status, by internal id. */
  Optional<UserRef> findUser(Long userId);

  /**
   * Admin decision on a broker profile: {@code verify} sets VERIFIED (+ verified_at), otherwise
   * REJECTED. Returns the profile id (= the broker's internal user id). Throws 404 {@code
   * BROKER_PROFILE_NOT_FOUND} when the user or the profile does not exist, 409 {@code
   * INVALID_STATUS_TRANSITION} when the profile already has the target status.
   */
  Long decideBrokerVerification(String userPublicId, boolean verify, Instant now);
}
