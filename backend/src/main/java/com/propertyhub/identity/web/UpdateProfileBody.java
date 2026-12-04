package com.propertyhub.identity.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Contract schema UpdateProfile. */
public record UpdateProfileBody(
    @Size(max = 100) String fullName,
    @Email @Size(max = 254) String email,
    @Size(min = 1, max = 100) String preferredCity,
    @Pattern(regexp = "^(en|hi)$") String preferredLanguage,
    @Size(max = 26) String avatarMediaId) {}
