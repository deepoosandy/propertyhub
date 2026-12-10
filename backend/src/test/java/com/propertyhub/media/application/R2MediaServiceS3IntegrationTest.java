package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.shared.security.InMemoryRateLimiter;
import com.propertyhub.shared.security.RateLimitRule;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * Upload path end to end with R2 storage (T-034): {@link MediaService} + {@link R2Storage} against
 * a real S3 API ({@code rclone serve s3}). Asset URLs must be MEDIA_PUBLIC_BASE_URL + bucket key,
 * and a failed save removes every stored variant.
 */
@Testcontainers(disabledWithoutDocker = true)
class R2MediaServiceS3IntegrationTest {

  private static final String BUCKET = "propertyhub-media-svc";
  private static final String BASE_URL = "https://media.example.in/";
  private static final String USER = "01USERPUBLICID000000000000";

  @Container
  static final GenericContainer<?> S3 =
      new GenericContainer<>(DockerImageName.parse("rclone/rclone:1.76.1"))
          .withCommand(
              "serve", "s3", "/data", "--addr", ":8080", "--auth-key", "testkey,testsecret")
          .withExposedPorts(8080)
          .waitingFor(Wait.forListeningPort());

  private static S3Client client;

  private final MediaAssetRepository assets = mock(MediaAssetRepository.class);
  private final ImageProcessor processor = mock(ImageProcessor.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC);
  private MediaService service;

  @BeforeAll
  static void bucket() {
    client =
        R2StorageConfig.buildClient(
            new R2Properties(
                null,
                "http://" + S3.getHost() + ":" + S3.getMappedPort(8080),
                "testkey",
                "testsecret",
                BUCKET));
    client.createBucket(b -> b.bucket(BUCKET));
  }

  @AfterAll
  static void close() {
    if (client != null) {
      client.close();
    }
  }

  @BeforeEach
  void setUp() {
    MediaProperties properties =
        new MediaProperties(
            DataSize.ofMegabytes(10),
            50_000_000L,
            0.82f,
            new MediaProperties.Variants(320, 640, 1280),
            "unused",
            BASE_URL,
            4,
            Duration.ofSeconds(10),
            new RateLimitRule(30, Duration.ofHours(1)));
    service =
        new MediaService(
            assets,
            processor,
            new R2Storage(client, BUCKET),
            identity,
            properties,
            new InMemoryRateLimiter(clock),
            clock);
    when(identity.findActiveUserId(USER)).thenReturn(Optional.of(42L));
  }

  @Test
  void uploadedVariantsAreInTheBucketAtTheKeysOfTheirPublicUrls() {
    byte[] upload = {9, 8, 7, 6};
    when(processor.process(upload)).thenReturn(processed());
    when(assets.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

    MediaAssetRef ref =
        service.uploadImage(USER, upload.length, () -> new ByteArrayInputStream(upload));

    String prefix = BASE_URL + "2026/12/" + ref.publicId() + "/";
    Map<String, String> urls =
        Map.of("thumb", ref.urls().thumb(), "card", ref.urls().card(), "large", ref.urls().large());
    for (Map.Entry<String, String> e : urls.entrySet()) {
      assertThat(e.getValue()).isEqualTo(prefix + e.getKey() + ".jpg");
      String key = e.getValue().substring(BASE_URL.length());
      ResponseBytes<GetObjectResponse> stored =
          client.getObjectAsBytes(b -> b.bucket(BUCKET).key(key));
      assertThat(stored.response().contentType()).isEqualTo("image/jpeg");
      assertThat(stored.asByteArray()).isEqualTo(processed().variants().get(e.getKey()));
    }
  }

  @Test
  void failedSaveRemovesAllStoredVariants() {
    byte[] upload = {1, 1, 2, 3};
    when(processor.process(upload)).thenReturn(processed());
    when(assets.saveAndFlush(any())).thenThrow(new IllegalStateException("db down"));
    List<String> before = keys();

    assertThatThrownBy(
            () -> service.uploadImage(USER, upload.length, () -> new ByteArrayInputStream(upload)))
        .isInstanceOf(RuntimeException.class);

    assertThat(keys()).containsExactlyInAnyOrderElementsOf(before);
  }

  private static List<String> keys() {
    return client.listObjectsV2(b -> b.bucket(BUCKET)).contents().stream()
        .map(S3Object::key)
        .toList();
  }

  private static ProcessedImage processed() {
    Map<String, byte[]> variants = new LinkedHashMap<>();
    variants.put("thumb", new byte[] {(byte) 0xFF, (byte) 0xD8, 1});
    variants.put("card", new byte[] {(byte) 0xFF, (byte) 0xD8, 2});
    variants.put("large", new byte[] {(byte) 0xFF, (byte) 0xD8, 3});
    return new ProcessedImage("image/jpeg", 1600, 1200, variants);
  }
}
