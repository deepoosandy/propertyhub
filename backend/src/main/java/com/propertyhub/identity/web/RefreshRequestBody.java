package com.propertyhub.identity.web;

import jakarta.validation.constraints.Size;

/** Contract schema RefreshRequest (mobile clients). */
public record RefreshRequestBody(@Size(max = 512) String refreshToken) {}
