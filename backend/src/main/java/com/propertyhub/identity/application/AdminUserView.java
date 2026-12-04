package com.propertyhub.identity.application;

import java.time.Instant;
import java.util.List;

/** Contract schema AdminUser: UserProfile plus {@code active} and {@code createdAt}. */
public record AdminUserView(
    String id,
    String fullName,
    String phone,
    String email,
    List<String> roles,
    String preferredCity,
    String preferredLanguage,
    String avatarUrl,
    BrokerProfileView brokerProfile,
    boolean active,
    Instant createdAt) {}
