package com.propertyhub.media.application;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.media.r2.*}: Cloudflare R2 bucket for media when {@code app.media.storage=r2}. The
 * endpoint defaults to {@code https://<accountId>.r2.cloudflarestorage.com}; set {@code endpoint}
 * only for another jurisdiction or an S3-compatible test server. Secrets come from the environment
 * and are never logged ({@link #toString()} redacts them).
 */
@ConfigurationProperties("app.media.r2")
public record R2Properties(
    String accountId, String endpoint, String accessKeyId, String secretAccessKey, String bucket) {

  /** Fails fast, naming only the missing environment variables (never values). */
  void requireComplete() {
    List<String> missing = new ArrayList<>();
    if (isBlank(accountId) && isBlank(endpoint)) {
      missing.add("R2_ACCOUNT_ID");
    }
    if (isBlank(accessKeyId)) {
      missing.add("R2_ACCESS_KEY_ID");
    }
    if (isBlank(secretAccessKey)) {
      missing.add("R2_SECRET_ACCESS_KEY");
    }
    if (isBlank(bucket)) {
      missing.add("R2_MEDIA_BUCKET");
    }
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          "app.media.storage=r2 needs these environment variables: " + String.join(", ", missing));
    }
  }

  URI endpointUri() {
    return URI.create(
        isBlank(endpoint)
            ? "https://" + accountId.strip() + ".r2.cloudflarestorage.com"
            : endpoint.strip());
  }

  @Override
  public String toString() {
    return "R2Properties[endpoint=%s, bucket=%s, credentials=<redacted>]"
        .formatted(isBlank(accountId) && isBlank(endpoint) ? "" : endpointUri(), bucket);
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
