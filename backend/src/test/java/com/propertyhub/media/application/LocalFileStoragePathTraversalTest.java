package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

/** QA: no storage path may escape or replace the storage root. */
class LocalFileStoragePathTraversalTest {

  @TempDir Path parent;

  private Path root() throws IOException {
    return Files.createDirectories(parent.resolve("root"));
  }

  private LocalFileStorage storage(Path root) {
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

  @ParameterizedTest
  @ValueSource(
      strings = {
        "../escape.jpg",
        "2026/../../escape.jpg",
        "2026/12/../../../escape.jpg",
        "./../escape.jpg",
        "/etc/escape.jpg",
        "",
        ".",
        "2026/.."
      })
  void writeRejectsPathsOutsideOrEqualToRoot(String path) throws IOException {
    LocalFileStorage storage = storage(root());

    assertThatThrownBy(() -> storage.write(path, new byte[] {1}))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(parent.resolve("escape.jpg")).doesNotExist();
  }

  @ParameterizedTest
  @ValueSource(strings = {"..", "../root", "", "a/../..", "/"})
  void deleteAllRejectsRootAndOutsidePaths(String prefix) throws IOException {
    Path root = root();
    Files.writeString(parent.resolve("keep.txt"), "x");
    Files.writeString(root.resolve("keep.txt"), "x");

    assertThatThrownBy(() -> storage(root).deleteAll(prefix))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(parent.resolve("keep.txt")).exists();
    assertThat(root.resolve("keep.txt")).exists();
  }

  @Test
  void siblingDirectorySharingThePrefixIsOutsideTheRoot() throws IOException {
    // "root-evil" starts with the same characters as "root" but is not inside it.
    LocalFileStorage storage = storage(root());

    assertThatThrownBy(() -> storage.write("../root-evil/x.jpg", new byte[] {1}))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(parent.resolve("root-evil")).doesNotExist();
  }

  @Test
  void overwriteLeavesNoTempFilesBehind() throws IOException {
    Path root = root();
    LocalFileStorage storage = storage(root);

    storage.write("k/large.jpg", new byte[] {1});
    storage.write("k/large.jpg", new byte[] {2});

    assertThat(Files.readAllBytes(root.resolve("k/large.jpg"))).containsExactly(2);
    try (var files = Files.list(root.resolve("k"))) {
      assertThat(files.map(p -> p.getFileName().toString())).containsExactly("large.jpg");
    }
  }
}
