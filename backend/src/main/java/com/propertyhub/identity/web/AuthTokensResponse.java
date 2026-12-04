package com.propertyhub.identity.web;

import com.propertyhub.identity.application.UserProfileView;

/** Contract schema AuthTokens. {@code refreshToken} is only set for mobile clients. */
public record AuthTokensResponse(
    String accessToken,
    long accessTokenExpiresIn,
    String refreshToken,
    boolean otpRequired,
    UserProfileView user) {}
