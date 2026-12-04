package com.propertyhub.identity.web;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Contract schema BrokerProfileInput; {@code operatingCities} are city slugs. */
public record BrokerProfileBody(
    @Size(max = 150) String agencyName,
    @Size(max = 50) String reraNumber,
    @Size(max = 300) String officeAddress,
    @NotNull @Size(min = 1) List<@NotBlank @Size(max = 100) String> operatingCities,
    @Min(0) Integer yearsExperience,
    @Size(max = 1000) String bio) {}
