package com.propertyhub.identity.web;

import com.propertyhub.identity.domain.OtpPurpose;
import com.propertyhub.identity.domain.PhoneNumbers;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Contract schema OtpRequest. */
public record OtpRequestBody(
    @NotNull @Pattern(regexp = PhoneNumbers.E164_INDIA_MOBILE) String phone,
    @NotNull OtpPurpose purpose) {}
