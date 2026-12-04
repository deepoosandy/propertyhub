package com.propertyhub.identity.application;

import java.util.List;

/** PUT semantics: replaces all broker-editable fields. */
public record BrokerProfileCommand(
    String agencyName,
    String reraNumber,
    String officeAddress,
    List<String> operatingCities,
    Integer yearsExperience,
    String bio) {}
