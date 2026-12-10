package com.propertyhub.media.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.propertyhub.media.application.R2Properties;
import com.propertyhub.media.application.R2Storage;
import com.propertyhub.media.application.R2StorageTestClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

/**
 * {@link R2Storage} with the production client settings (path-style, region auto, checksums only
 * when required) against a real S3 API: {@code rclone serve s3} (MinIO no longer publishes images).
 * Content-Type and Cache-Control on upload are asserted in {@code R2StorageTest}.
 */
@Testcontainers(disabledWithoutDocker = true)
class R2StorageS3IntegrationTest {

  private static final String BUCKET = "propertyhub-media";

  @Container
  static final GenericContainer<?> S3 =
      new GenericContainer<>(DockerImageName.parse("rclone/rclone:1.76.1"))
          .withCommand(
              "serve", "s3", "/data", "--addr", ":8080", "--auth-key", "testkey,testsecret")
          .withExposedPorts(8080)
          .waitingFor(Wait.forListeningPort());

  private static S3Client client;
  private static R2Storage storage;

  @BeforeAll
  static void setUp() {
    R2Properties properties =
        new R2Properties(
            null,
            "http://" + S3.getHost() + ":" + S3.getMappedPort(8080),
            "testkey",
            "testsecret",
            BUCKET);
    client = R2StorageTestClients.build(properties);
    client.createBucket(b -> b.bucket(BUCKET));
    storage = new R2Storage(client, BUCKET);
  }

  @AfterAll
  static void tearDown() {
    if (client != null) {
      client.close();
    }
  }

  @Test
  void writesReadsAndDeletesAnAssetFolder() {
    byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3};
    storage.write("2026/12/ASSET1/thumb.jpg", jpeg);
    storage.write("2026/12/ASSET1/large.jpg", jpeg);
    storage.write("2026/12/ASSET10/thumb.jpg", jpeg);

    ResponseBytes<GetObjectResponse> stored =
        client.getObjectAsBytes(b -> b.bucket(BUCKET).key("2026/12/ASSET1/thumb.jpg"));
    assertThat(stored.asByteArray()).isEqualTo(jpeg);
    assertThat(stored.response().contentType()).isEqualTo("image/jpeg");

    storage.deleteAll("2026/12/ASSET1");

    assertThat(keys()).containsExactly("2026/12/ASSET10/thumb.jpg");
    storage.deleteAll("2026/12/ASSET1");
  }

  private static java.util.List<String> keys() {
    return client.listObjectsV2(b -> b.bucket(BUCKET)).contents().stream()
        .map(o -> o.key())
        .toList();
  }
}
