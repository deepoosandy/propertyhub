package com.propertyhub.media.application;

/** Blob storage for media files, addressed by relative paths such as {@code 2026/12/<id>/x.jpg}. */
public interface StoragePort {

  void write(String path, byte[] content);

  /** Deletes everything stored under the prefix (best effort, idempotent). */
  void deleteAll(String prefix);
}
