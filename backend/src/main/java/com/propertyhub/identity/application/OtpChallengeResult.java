package com.propertyhub.identity.application;

public record OtpChallengeResult(
    String challengeId, long expiresInSeconds, long resendAfterSeconds) {}
