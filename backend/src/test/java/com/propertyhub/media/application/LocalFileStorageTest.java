package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

class LocalFileStorageTest {

  @TempDir Path root;

  private LocalFileStorage storage() {
    return new LocalFileStorage(
        new MediaProperties(
            DataSize.ofMegabytes(10),
            1,
            0.8f,
            new MediaProperties.Variants(1, 2, 3),
            root.toString(),
            "/media/",
            1,
            java.time.Duration.ofSeconds(1),
            new com.propertyhub.shared.security.RateLimitRule(1, java.time.Duration.ofHours(1))));
  }

  @Test
  void writesAndDeletesUnderRoot() throws IOException {
    LocalFileStorage storage = storage();
    storage.write("2026/12/ABC/thumb.jpg", new byte[] {1, 2});

    assertThat(Files.readAllBytes(root.resolve("2026/12/ABC/thumb.jpg"))).containsExactly(1, 2);
    try (var files = Files.list(root.resolve("2026/12/ABC"))) {
      assertThat(files).hasSize(1);
    }

    storage.deleteAll("2026/12/ABC");
    assertThat(root.resolve("2026/12/ABC")).doesNotExist();
    storage.deleteAll("2026/12/ABC");
  }

  @Test
  void rejectsPathsEscapingTheRoot() {
    assertThatThrownBy(() -> storage().write("../outside.jpg", new byte[] {1}))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> storage().deleteAll(".."))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void storedFilesAreReadableByOtherUsers() throws IOException {
    org.junit.jupiter.api.Assumptions.assumeTrue(
        Files.getFileStore(root).supportsFileAttributeView("posix"));
    storage().write("2026/12/PERM/card.jpg", new byte[] {1});

    assertThat(Files.getPosixFilePermissions(root.resolve("2026/12/PERM/card.jpg")))
        .isEqualTo(java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
  }
}
