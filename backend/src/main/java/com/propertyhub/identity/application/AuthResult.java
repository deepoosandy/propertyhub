package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.ClientType;

/** Successful sign-in or refresh. {@code refreshToken} is the raw value, shown once. */
public record AuthResult(
    String accessToken,
    long accessTokenExpiresIn,
    String refreshToken,
    long refreshTokenMaxAgeSeconds,
    ClientType client,
    UserProfileView user) {}
