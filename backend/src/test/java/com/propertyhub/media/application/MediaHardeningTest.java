package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.media.TestImages;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.domain.MediaAsset;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.media.domain.MediaStatus;
import com.propertyhub.shared.security.InMemoryRateLimiter;
import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.shared.web.TooManyRequestsException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.InputStreamSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

/** Review fixes: decode memory bound, processing slots, upload rate limit, dedup race, prod URL. */
class MediaHardeningTest {

  private static final String USER = "01USERPUBLICID000000000000";
  private static final long OWNER_ID = 42L;

  private final MediaAssetRepository assets = mock(MediaAssetRepository.class);
  private final ImageProcessor processor = mock(ImageProcessor.class);
  private final StoragePort storage = mock(StoragePort.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);

  @BeforeEach
  void knownUser() {
    when(identity.findActiveUserId(USER)).thenReturn(Optional.of(OWNER_ID));
    when(assets.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    when(processor.process(any())).thenReturn(processed());
  }

  private MediaService service(int slots, Duration wait, RateLimitRule rule) {
    MediaProperties d = MediaTestProperties.defaults();
    MediaProperties props =
        new MediaProperties(
            d.maxFileSize(),
            d.maxPixels(),
            d.jpegQuality(),
            d.variants(),
            d.storageRoot(),
            d.publicBaseUrl(),
            slots,
            wait,
            rule);
    return new MediaService(
        assets, processor, storage, identity, props, new InMemoryRateLimiter(clock), clock);
  }

  private static InputStreamSource source(byte... bytes) {
    return () -> new ByteArrayInputStream(bytes);
  }

  private static ProcessedImage processed() {
    Map<String, byte[]> variants = new LinkedHashMap<>();
    variants.put("thumb", new byte[] {1});
    variants.put("card", new byte[] {2});
    variants.put("large", new byte[] {3});
    return new ProcessedImage("image/png", 800, 600, variants);
  }

  @Test
  void subsamplingFollowsTheLongestSide() {
    assertThat(ImageProcessor.subsampling(2559, 19538, 1280)).isEqualTo(8);
    assertThat(ImageProcessor.subsampling(19538, 2559, 1280)).isEqualTo(8);
    assertThat(ImageProcessor.subsampling(4000, 3000, 1280)).isEqualTo(2);
    assertThat(ImageProcessor.subsampling(2560, 100, 1280)).isEqualTo(1);
    assertThat(ImageProcessor.subsampling(800, 600, 1280)).isEqualTo(1);
  }

  @Test
  void tallNarrowHeaderDoesNotDecodeFullSize() {
    ImageProcessor real = new ImageProcessor(MediaTestProperties.defaults());
    // Just under the 50 MP cap; the header-only body fails to decode instead of allocating 200 MB.
    assertThatThrownBy(() -> real.process(TestImages.pngHeaderOnly(2559, 19538)))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.getCode()).isEqualTo("MEDIA_INVALID_IMAGE"));
  }

  @Test
  void tallImageIsDecodedSubsampled() throws Exception {
    ImageProcessor real = new ImageProcessor(MediaTestProperties.defaults());
    ProcessedImage image = real.process(TestImages.jpeg(300, 6000));
    assertThat(image.width()).isEqualTo(300);
    assertThat(image.height()).isEqualTo(6000);
    BufferedImage large = ImageIO.read(new ByteArrayInputStream(image.variants().get("large")));
    // ceil(6000 / 2560) = 3 → decoded at 100 x 2000
    assertThat(large.getWidth()).isEqualTo(100);
    assertThat(large.getHeight()).isEqualTo(2000);
  }

  @Test
  void busyProcessingSlotsTimeOutWithMediaBusy() throws Exception {
    CountDownLatch inside = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    when(processor.process(any()))
        .thenAnswer(inv -> {
          inside.countDown();
          release.await(5, TimeUnit.SECONDS);
          return processed();
        });
    MediaService service =
        service(1, Duration.ofMillis(100), new RateLimitRule(30, Duration.ofHours(1)));

    CompletableFuture<MediaAssetRef> first =
        CompletableFuture.supplyAsync(
            () -> service.uploadImage(USER, 2, source((byte) 1, (byte) 2)));
    assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
    assertThatThrownBy(() -> service.uploadImage(USER, 2, source((byte) 3, (byte) 4)))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(e.getCode()).isEqualTo("MEDIA_BUSY");
            });
    release.countDown();
    assertThat(first.get(5, TimeUnit.SECONDS)).isNotNull();
    // the slot is free again
    assertThatCode(() -> service.uploadImage(USER, 2, source((byte) 5, (byte) 6)))
        .doesNotThrowAnyException();
  }

  @Test
  void uploadsAreRateLimitedPerUser() {
    MediaService service =
        service(4, Duration.ofSeconds(1), new RateLimitRule(2, Duration.ofHours(1)));
    service.uploadImage(USER, 1, source((byte) 1));
    service.uploadImage(USER, 1, source((byte) 2));
    assertThatThrownBy(() -> service.uploadImage(USER, 1, source((byte) 3)))
        .isInstanceOfSatisfying(
            TooManyRequestsException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
              assertThat(e.getCode()).isEqualTo("MEDIA_RATE_LIMITED");
              assertThat(e.getRetryAfterSeconds()).isPositive();
            });
  }

  @Test
  void concurrentDuplicateUploadReturnsTheWinner() {
    MediaAsset winner =
        MediaAsset.newImage(
            "01JDZ5B8Y3M2K7Q9W4XRT6VN0B", OWNER_ID, "2026/12/w", "image/png", 2, "x");
    winner.markProcessed(800, 600, Map.of("thumb", "t", "card", "c", "large", "l"));
    when(assets.findFirstByOwnerUserIdAndChecksumSha256AndStatus(
            eq(OWNER_ID), anyString(), eq(MediaStatus.PROCESSED)))
        .thenReturn(Optional.empty(), Optional.of(winner));
    when(assets.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

    MediaAssetRef ref =
        service(4, Duration.ofSeconds(1), new RateLimitRule(30, Duration.ofHours(1)))
            .uploadImage(USER, 2, source((byte) 1, (byte) 2));

    assertThat(ref.publicId()).isEqualTo("01JDZ5B8Y3M2K7Q9W4XRT6VN0B");
    verify(storage).deleteAll(any());
  }

  @Test
  void prodMediaUrlMustBeAbsolute() {
    assertThatCode(() -> AbsoluteMediaUrlCheck.requireAbsolute("https://cdn.example/media/"))
        .doesNotThrowAnyException();
    for (String bad : new String[] {"/media/", "media", "ftp://x/media", "", "https://"}) {
      assertThatThrownBy(() -> AbsoluteMediaUrlCheck.requireAbsolute(bad))
          .as(bad)
          .isInstanceOf(IllegalStateException.class);
    }
  }
}
