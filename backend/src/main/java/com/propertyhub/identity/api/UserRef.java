package com.propertyhub.identity.api;

import java.util.Set;

/**
 * A user as seen by other modules. {@code id} is internal (store it, never expose it). {@code
 * roles} are role names ({@code USER}, {@code BROKER}, {@code MODERATOR}, {@code ADMIN}); {@code
 * brokerVerificationStatus} ({@code UNVERIFIED}, {@code PENDING}, {@code VERIFIED}, {@code
 * REJECTED}) and {@code agencyName} are null when the user has no broker profile.
 */
public record UserRef(
    Long id,
    String publicId,
    String fullName,
    boolean active,
    Set<String> roles,
    String brokerVerificationStatus,
    String agencyName) {

  public static final String ROLE_BROKER = "BROKER";
  public static final String VERIFIED = "VERIFIED";

  public boolean hasRole(String role) {
    return roles.contains(role);
  }

  public boolean isVerifiedBroker() {
    return VERIFIED.equals(brokerVerificationStatus);
  }
}
