package com.propertyhub.listing.web;

import com.propertyhub.listing.application.PhotoInput;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Body of {@code PUT /properties/{publicId}/media}. */
public record PhotosBody(@NotNull @Size(max = 30) List<@NotNull @Valid PhotoInput> items) {}
