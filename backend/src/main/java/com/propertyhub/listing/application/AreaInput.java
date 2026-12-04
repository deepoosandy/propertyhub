package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.AreaUnit;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

/** Contract schema {@code Area} as input; {@code sqft} is computed by the server. */
public record AreaInput(
    @NotNull @Positive @Digits(integer = 7, fraction = 2) BigDecimal value,
    @NotNull AreaUnit unit) {}
