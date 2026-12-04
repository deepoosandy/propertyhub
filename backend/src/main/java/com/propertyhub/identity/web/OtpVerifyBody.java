package com.propertyhub.identity.web;

import com.propertyhub.identity.domain.ClientType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Contract schema OtpVerify; {@code client} defaults to WEB. */
public record OtpVerifyBody(
    @NotBlank @Size(max = 26) String challengeId,
    @NotNull @Pattern(regexp = "^[0-9]{6}$") String code,
    ClientType client) {}
