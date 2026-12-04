package com.propertyhub.location.web;

import jakarta.validation.constraints.NotNull;

public record ActiveToggleBody(@NotNull Boolean active) {}
