package com.propertyhub.identity.domain;

/**
 * Admin user search filters; all optional. At most one of {@code nameContains} / {@code
 * phoneSuffix} is set (a digits-only query searches the phone, anything else the name).
 */
public record UserSearchCriteria(
    String nameContains, String phoneSuffix, Role role, VerificationStatus brokerVerification) {}
