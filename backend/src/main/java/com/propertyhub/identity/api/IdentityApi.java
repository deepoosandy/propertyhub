package com.propertyhub.identity.api;

import java.time.Instant;
import java.util.List;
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

  /** Contact details of the ACTIVE user with this public id (JWT subject); empty otherwise. */
  Optional<UserContact> findActiveContact(String publicId);

  /** Contact details of a user (any status), by internal id. */
  Optional<UserContact> findContact(Long userId);

  /** Internal id of the ACTIVE user registered with this E.164 phone; empty otherwise. */
  Optional<Long> findActiveUserIdByPhone(String phone);

  /** E.164 form of an Indian mobile number typed in a common way; empty when it is not one. */
  Optional<String> normalizePhone(String raw);

  /**
   * Verifies and consumes an {@code ENQUIRY} OTP challenge sent to {@code phone} (same rules as
   * login: TTL, max attempts, per-IP verify rate limit). Runs in its own transaction so failed
   * attempts are counted even when the caller rolls back. Returns the verified E.164 phone. Errors:
   * 400 {@code OTP_INVALID} (unknown, consumed, other purpose or other phone, wrong code), 400
   * {@code OTP_EXPIRED}, 400 {@code OTP_ATTEMPTS_EXCEEDED}, 429 {@code RATE_LIMITED}.
   */
  String verifyEnquiryOtp(String challengeId, String code, String phone, String ip);

  /**
   * Internal ids of the cities a broker operates in (broker profile); empty when the user has no
   * broker profile.
   */
  List<Long> findBrokerOperatingCityIds(Long userId);
}
