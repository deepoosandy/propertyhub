package com.propertyhub.identity.web;

import com.propertyhub.identity.domain.OtpPurpose;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Contract schema OtpRequest. */
public record OtpRequestBody(
    @NotNull @Pattern(regexp = "^\\+91[6-9][0-9]{9}$") String phone, @NotNull OtpPurpose purpose) {}
