package com.propertyhub.identity.application;

import java.util.List;

/** Contract schema UserProfile. */
public record UserProfileView(
    String id,
    String fullName,
    String phone,
    String email,
    List<String> roles,
    String preferredCity,
    String preferredLanguage,
    String avatarUrl,
    BrokerProfileView brokerProfile) {}
