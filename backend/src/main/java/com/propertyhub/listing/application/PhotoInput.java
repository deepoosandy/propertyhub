package com.propertyhub.listing.application;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** One item of {@code PUT /properties/{publicId}/media}: an uploaded media id in display order. */
public record PhotoInput(
    @NotBlank @Size(max = 26) String mediaId,
    @JsonProperty("isCover") Boolean isCover,
    @Size(max = 120) String caption) {}
