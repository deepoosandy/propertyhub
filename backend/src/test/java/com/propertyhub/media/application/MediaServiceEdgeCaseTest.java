package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.domain.MediaAsset;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.media.domain.MediaStatus;
import com.propertyhub.shared.web.ApiException;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.InputStreamSource;
import org.springframework.http.HttpStatus;

/** QA edge cases: size boundary, per-owner dedup, storage keys never derived from user input. */
class MediaServiceEdgeCaseTest {

  private static final String USER = "01USERPUBLICID000000000000";
  private static final long OWNER_ID = 42L;
  private static final int TEN_MB = 10 * 1024 * 1024;

  private final MediaAssetRepository assets = mock(MediaAssetRepository.class);
  private final ImageProcessor processor = mock(ImageProcessor.class);
  private final StoragePort storage = mock(StoragePort.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  // Local midnight in India is still the previous UTC month: keys must use UTC.
  private final Clock clock = Clock.fixed(Instant.parse("2026-01-31T23:59:59Z"), ZoneOffset.UTC);
  private final MediaService service =
      new MediaService(
          assets,
          processor,
          storage,
          identity,
          MediaTestProperties.defaults(),
          new com.propertyhub.shared.security.InMemoryRateLimiter(clock),
          clock);

  @BeforeEach
  void knownUser() {
    when(identity.findActiveUserId(USER)).thenReturn(Optional.of(OWNER_ID));
    when(assets.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
  }

  private static InputStreamSource source(byte[] bytes) {
    return () -> new ByteArrayInputStream(bytes);
  }

  private static ProcessedImage processed() {
    Map<String, byte[]> variants = new LinkedHashMap<>();
    variants.put("thumb", new byte[] {1});
    variants.put("card", new byte[] {2});
    variants.put("large", new byte[] {3});
    return new ProcessedImage("image/jpeg", 100, 50, variants);
  }

  @Test
  void exactlyTenMegabytesIsAccepted() {
    byte[] exact = new byte[TEN_MB];
    when(processor.process(any())).thenReturn(processed());

    service.uploadImage(USER, exact.length, source(exact));

    ArgumentCaptor<byte[]> processedBytes = ArgumentCaptor.forClass(byte[].class);
    verify(processor).process(processedBytes.capture());
    assertThat(processedBytes.getValue()).hasSize(TEN_MB);
    ArgumentCaptor<MediaAsset> saved = ArgumentCaptor.forClass(MediaAsset.class);
    verify(assets).saveAndFlush(saved.capture());
    assertThat(saved.getValue().getSizeBytes()).isEqualTo(TEN_MB);
  }

  @Test
  void oneByteOverTenMegabytesIsTooLarge() {
    byte[] over = new byte[TEN_MB + 1];
    assertThatThrownBy(() -> service.uploadImage(USER, over.length, source(over)))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.getStatus()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
              assertThat(e.getCode()).isEqualTo("MEDIA_TOO_LARGE");
            });
    verify(processor, never()).process(any());
  }

  @Test
  void declaredSizeLargerThanContentStillStoresActualSize() {
    when(processor.process(any())).thenReturn(processed());

    service.uploadImage(USER, 5_000, source(new byte[] {9, 8, 7}));

    ArgumentCaptor<MediaAsset> saved = ArgumentCaptor.forClass(MediaAsset.class);
    verify(assets).saveAndFlush(saved.capture());
    assertThat(saved.getValue().getSizeBytes()).isEqualTo(3);
  }

  @Test
  void dedupLookupIsScopedToTheCallerAndProcessedAssetsOnly() {
    when(processor.process(any())).thenReturn(processed());

    service.uploadImage(USER, 3, source(new byte[] {1, 2, 3}));

    verify(assets)
        .findFirstByOwnerUserIdAndChecksumSha256AndStatus(
            eq(OWNER_ID), anyString(), eq(MediaStatus.PROCESSED));
  }

  @Test
  void otherOwnersIdenticalBytesAreNotReused() {
    String other = "01OTHERUSER000000000000000";
    when(identity.findActiveUserId(other)).thenReturn(Optional.of(7L));
    MediaAsset mine =
        MediaAsset.newImage(
            com.propertyhub.shared.util.Ulid.generate(),
            OWNER_ID,
            "2026/01/m",
            "image/jpeg",
            3,
            "x");
    mine.markProcessed(1, 1, Map.of("thumb", "2026/01/m/thumb.jpg"));
    when(assets.findFirstByOwnerUserIdAndChecksumSha256AndStatus(
            eq(OWNER_ID), anyString(), eq(MediaStatus.PROCESSED)))
        .thenReturn(Optional.of(mine));
    when(processor.process(any())).thenReturn(processed());

    MediaAssetRef ref = service.uploadImage(other, 3, source(new byte[] {1, 2, 3}));

    assertThat(ref.publicId()).isNotEqualTo(mine.getPublicId());
    assertThat(ref.ownerUserId()).isEqualTo(7L);
  }

  @Test
  void storageKeysUseUtcDateAndGeneratedIdOnly() {
    when(processor.process(any())).thenReturn(processed());

    service.uploadImage(USER, 3, source(new byte[] {1, 2, 3}));

    ArgumentCaptor<String> paths = ArgumentCaptor.forClass(String.class);
    verify(storage, times(3)).write(paths.capture(), any());
    assertThat(paths.getAllValues())
        .allSatisfy(p ->
            assertThat(p)
                .matches("2026/01/[0-9A-Z]{26}/(thumb|card|large)\\.jpg")
                .doesNotContain(".."));
  }

  @Test
  void processingFailureStoresNothingAndSavesNothing() {
    when(processor.process(any())).thenThrow(new UnsupportedMediaException());

    assertThatThrownBy(() -> service.uploadImage(USER, 3, source(new byte[] {1, 2, 3})))
        .isInstanceOf(UnsupportedMediaException.class);

    verify(storage, never()).write(anyString(), any());
    verify(assets, never()).saveAndFlush(any());
  }
}
