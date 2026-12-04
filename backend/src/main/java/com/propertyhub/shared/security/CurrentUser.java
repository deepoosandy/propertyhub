package com.propertyhub.shared.security;

import java.util.Set;

/**
 * Authenticated caller resolved from the access token. Declare it as a controller method parameter;
 * {@code publicId} is the user's external id.
 */
public record CurrentUser(String publicId, Set<String> roles) {

  public boolean hasRole(String role) {
    return roles.contains(role);
  }
}
