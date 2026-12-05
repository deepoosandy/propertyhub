package com.propertyhub.identity.application;

import com.propertyhub.identity.domain.Role;
import com.propertyhub.identity.domain.VerificationStatus;

/** GET /admin/users filters as received (already length-validated); all optional. */
public record AdminUserQuery(String q, Role role, VerificationStatus brokerVerification) {}
