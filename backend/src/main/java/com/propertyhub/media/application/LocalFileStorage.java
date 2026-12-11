package com.propertyhub.media.application;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Stores files under {@code app.media.storage-root} on the local disk (a volume in Docker). Used
 * when {@code app.media.storage=local} (default for local and test; R2 in staging/prod).
 */
@Component
@ConditionalOnProperty(name = "app.media.storage", havingValue = "local", matchIfMissing = true)
public class LocalFileStorage implements StoragePort {

  private static final Logger log = LoggerFactory.getLogger(LocalFileStorage.class);

  /**
   * Temp files are created owner-only (0600); stored photos must be readable by Nginx (another
   * user, serves /media/) and the photo backup, so they become 0644 before the atomic move.
   */
  static final Set<PosixFilePermission> PUBLIC_FILE = PosixFilePermissions.fromString("rw-r--r--");

  private final Path root;

  public LocalFileStorage(MediaProperties properties) {
    this.root = Path.of(properties.storageRoot()).toAbsolutePath().normalize();
  }

  @Override
  public void write(String path, byte[] content) {
    Path target = resolve(path);
    try {
      Files.createDirectories(target.getParent());
      Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
      try {
        Files.write(temp, content);
        if (Files.getFileStore(temp).supportsFileAttributeView("posix")) {
          Files.setPosixFilePermissions(temp, PUBLIC_FILE);
        }
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(temp);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not store media file", e);
    }
  }

  @Override
  public void deleteAll(String prefix) {
    Path target = resolve(prefix);
    if (!Files.exists(target)) {
      return;
    }
    try (Stream<Path> paths = Files.walk(target)) {
      paths.sorted(Comparator.reverseOrder()).forEach(LocalFileStorage::deleteQuietly);
    } catch (IOException e) {
      log.warn("event=media_delete_failed prefix={}", prefix, e);
    }
  }

  private Path resolve(String path) {
    Path resolved = root.resolve(path).normalize();
    if (!resolved.startsWith(root) || resolved.equals(root)) {
      throw new IllegalArgumentException("Storage path escapes the storage root");
    }
    return resolved;
  }

  private static void deleteQuietly(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException e) {
      log.warn("event=media_delete_failed path={}", path.getFileName(), e);
    }
  }
}
