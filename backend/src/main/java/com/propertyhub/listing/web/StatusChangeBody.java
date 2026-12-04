package com.propertyhub.listing.web;

import com.propertyhub.listing.domain.StatusAction;
import jakarta.validation.constraints.NotNull;

/** Body of {@code POST /properties/{publicId}/status}. */
public record StatusChangeBody(@NotNull StatusAction action) {}
