package com.propertyhub.listing.application;

import java.text.Normalizer;
import java.util.Locale;

/** URL slug from title + locality name (not unique; the public id identifies a listing). */
final class Slugs {

  static final int MAX_LENGTH = 200;
  static final String FALLBACK = "property";

  private Slugs() {}

  static String of(String title, String localityName) {
    String text = localityName == null ? title : title + " " + localityName;
    String slug =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
    if (slug.length() > MAX_LENGTH) {
      slug = slug.substring(0, MAX_LENGTH).replaceAll("-+$", "");
    }
    return slug.isEmpty() ? FALLBACK : slug;
  }
}
