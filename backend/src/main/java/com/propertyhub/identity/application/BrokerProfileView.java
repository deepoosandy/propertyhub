package com.propertyhub.identity.application;

import java.util.List;

/** Contract schema BrokerProfile. */
public record BrokerProfileView(
    String agencyName,
    String reraNumber,
    String officeAddress,
    List<String> operatingCities,
    Integer yearsExperience,
    String bio,
    String verificationStatus) {}
