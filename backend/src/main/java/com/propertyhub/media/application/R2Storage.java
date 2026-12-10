package com.propertyhub.media.application;

import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * Stores media in a Cloudflare R2 bucket (S3 API, ADR-009 amendment 2026-12-10); the bucket is
 * served publicly from {@code MEDIA_PUBLIC_BASE_URL}. Keys equal the relative storage paths, so the
 * database never holds absolute URLs. Created by {@link R2StorageConfig}.
 */
public class R2Storage implements StoragePort {

  /** Keys are unique per upload, so browsers and the CDN may cache them forever. */
  static final String CACHE_CONTROL = "public, max-age=31536000, immutable";

  private static final Logger log = LoggerFactory.getLogger(R2Storage.class);

  private final S3Client client;
  private final String bucket;

  public R2Storage(S3Client client, String bucket) {
    this.client = client;
    this.bucket = bucket;
  }

  @Override
  public void write(String path, byte[] content) {
    String key = key(path);
    try {
      client.putObject(
          PutObjectRequest.builder()
              .bucket(bucket)
              .key(key)
              .contentType(contentType(key))
              .cacheControl(CACHE_CONTROL)
              .contentLength((long) content.length)
              .build(),
          RequestBody.fromBytes(content));
    } catch (SdkException e) {
      throw new IllegalStateException("Could not store media file", e);
    }
  }

  @Override
  public void deleteAll(String prefix) {
    String keyPrefix = key(prefix);
    String folder = keyPrefix.endsWith("/") ? keyPrefix : keyPrefix + "/";
    try {
      List<String> keys =
          client
              .listObjectsV2Paginator(
                  ListObjectsV2Request.builder().bucket(bucket).prefix(folder).build())
              .contents()
              .stream()
              .map(S3Object::key)
              .toList();
      // A handful of variants per asset: single deletes avoid DeleteObjects' checksum header.
      for (String key : keys) {
        try {
          client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (SdkException e) {
          log.warn("event=media_delete_failed key={} error={}", key, e.getClass().getSimpleName());
        }
      }
    } catch (SdkException e) {
      log.warn(
          "event=media_delete_failed prefix={} error={}", prefix, e.getClass().getSimpleName());
    }
  }

  /** Relative keys only: no leading slash, no {@code ..} segments, no empty key. */
  private static String key(String path) {
    if (path == null
        || path.isBlank()
        || path.startsWith("/")
        || path.contains("\\")
        || List.of(path.split("/")).contains("..")) {
      throw new IllegalArgumentException("Invalid storage path");
    }
    return path;
  }

  static String contentType(String key) {
    String lower = key.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    if (lower.endsWith(".png")) {
      return "image/png";
    }
    if (lower.endsWith(".webp")) {
      return "image/webp";
    }
    return "application/octet-stream";
  }
}
