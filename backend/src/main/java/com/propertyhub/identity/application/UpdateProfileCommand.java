package com.propertyhub.identity.application;

/** PATCH semantics: {@code null} leaves the field unchanged. */
public record UpdateProfileCommand(
    String fullName,
    String email,
    String preferredCity,
    String preferredLanguage,
    String avatarMediaId) {}
