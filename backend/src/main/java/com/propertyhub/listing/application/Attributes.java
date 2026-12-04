package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.ListingErrors;
import com.propertyhub.shared.web.BadRequestException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bounds for the free-form {@code PropertyInput.attributes} JSON: at most {@value #MAX_KEYS}
 * top-level keys, nesting depth {@value #MAX_DEPTH} (the object itself is level 1) and {@value
 * #MAX_BYTES} bytes as UTF-8 JSON.
 */
final class Attributes {

  static final int MAX_KEYS = 30;
  static final int MAX_DEPTH = 3;
  static final int MAX_BYTES = 4096;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private Attributes() {}

  static void requireWithinLimits(Map<String, Object> attributes) {
    if (attributes == null) {
      return;
    }
    if (attributes.size() > MAX_KEYS) {
      throw invalid("at most " + MAX_KEYS + " keys");
    }
    if (depth(attributes) > MAX_DEPTH) {
      throw invalid("nesting deeper than " + MAX_DEPTH + " levels");
    }
    if (JSON.writeValueAsString(attributes).getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
      throw invalid("larger than " + MAX_BYTES + " bytes");
    }
  }

  private static int depth(Object value) {
    return switch (value) {
      case Map<?, ?> map -> 1 + map.values().stream().mapToInt(Attributes::depth).max().orElse(0);
      case Collection<?> list -> 1 + list.stream().mapToInt(Attributes::depth).max().orElse(0);
      case null, default -> 0;
    };
  }

  private static BadRequestException invalid(String reason) {
    return new BadRequestException(
        ListingErrors.INVALID_ATTRIBUTES, "attributes must not have " + reason);
  }
}
