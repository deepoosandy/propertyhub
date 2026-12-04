package com.propertyhub.identity.api;

import java.util.Optional;

/** Public facade of the identity module for other modules. */
public interface IdentityApi {

  /** Internal id of the ACTIVE user with this public id (JWT subject); empty otherwise. */
  Optional<Long> findActiveUserId(String publicId);
}
