package com.propertyhub.media.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.domain.MediaAsset;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.media.domain.MediaStatus;
import com.propertyhub.shared.util.Ulid;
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

class MediaServiceTest {

  private static final String USER = "01USERPUBLICID000000000000";
  private static final long OWNER_ID = 42L;
  private static final byte[] BYTES = {1, 2, 3, 4};

  private final MediaAssetRepository assets = mock(MediaAssetRepository.class);
  private final ImageProcessor processor = mock(ImageProcessor.class);
  private final StoragePort storage = mock(StoragePort.class);
  private final IdentityApi identity = mock(IdentityApi.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);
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
    return new ProcessedImage("image/png", 800, 600, variants);
  }

  private static void assertStatus(Throwable e, HttpStatus status, String code) {
    assertThat(e).isInstanceOf(ApiException.class);
    assertThat(((ApiException) e).getStatus()).isEqualTo(status);
    assertThat(((ApiException) e).getCode()).isEqualTo(code);
  }

  @Test
  void storesOnlyVariantsUnderDatedKeyAndRecordsProcessedAsset() {
    when(processor.process(BYTES)).thenReturn(processed());

    MediaAssetRef ref = service.uploadImage(USER, BYTES.length, source(BYTES));

    ArgumentCaptor<MediaAsset> saved = ArgumentCaptor.forClass(MediaAsset.class);
    verify(assets).saveAndFlush(saved.capture());
    MediaAsset asset = saved.getValue();
    String key = "2026/12/" + asset.getPublicId();
    assertThat(Ulid.isValid(asset.getPublicId())).isTrue();
    assertThat(asset.getStorageKey()).isEqualTo(key);
    assertThat(asset.getOwnerUserId()).isEqualTo(OWNER_ID);
    assertThat(asset.getStatus()).isEqualTo(MediaStatus.PROCESSED);
    assertThat(asset.getMimeType()).isEqualTo("image/png");
    assertThat(asset.getSizeBytes()).isEqualTo(4);
    assertThat(asset.getChecksumSha256())
        .isEqualTo("9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a");
    assertThat(asset.getVariants())
        .containsEntry("thumb", key + "/thumb.jpg")
        .containsEntry("large", key + "/large.jpg");
    verify(storage).write(key + "/thumb.jpg", new byte[] {1});
    verify(storage).write(key + "/card.jpg", new byte[] {2});
    verify(storage).write(key + "/large.jpg", new byte[] {3});
    assertThat(ref.publicId()).isEqualTo(asset.getPublicId());
    assertThat(ref.urls().card()).isEqualTo("/media/" + key + "/card.jpg");
    assertThat(ref.width()).isEqualTo(800);
    assertThat(ref.height()).isEqualTo(600);
  }

  @Test
  void sameOwnerSameBytesReturnsExistingAsset() {
    MediaAsset existing =
        MediaAsset.newImage(Ulid.generate(), OWNER_ID, "2026/11/x", "image/jpeg", 4, "sum");
    existing.markProcessed(10, 20, Map.of("thumb", "2026/11/x/thumb.jpg"));
    when(assets.findFirstByOwnerUserIdAndChecksumSha256AndStatus(
            eq(OWNER_ID), anyString(), eq(MediaStatus.PROCESSED)))
        .thenReturn(Optional.of(existing));

    MediaAssetRef ref = service.uploadImage(USER, BYTES.length, source(BYTES));

    assertThat(ref.publicId()).isEqualTo(existing.getPublicId());
    assertThat(ref.urls().thumb()).isEqualTo("/media/2026/11/x/thumb.jpg");
    verifyNoInteractions(processor, storage);
    verify(assets, never()).saveAndFlush(any());
  }

  @Test
  void declaredSizeOverLimitIsTooLarge() {
    long tooBig = 10L * 1024 * 1024 + 1;
    assertThatThrownBy(() -> service.uploadImage(USER, tooBig, source(BYTES)))
        .satisfies(e -> assertStatus(e, HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE"));
    verifyNoInteractions(processor, storage);
  }

  @Test
  void contentLongerThanLimitIsTooLargeEvenIfDeclaredSmall() {
    byte[] big = new byte[10 * 1024 * 1024 + 1];
    assertThatThrownBy(() -> service.uploadImage(USER, 10, source(big)))
        .satisfies(e -> assertStatus(e, HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE"));
    verifyNoInteractions(processor, storage);
  }

  @Test
  void emptyFileIsBadRequest() {
    assertThatThrownBy(() -> service.uploadImage(USER, 0, source(new byte[0])))
        .satisfies(e -> assertStatus(e, HttpStatus.BAD_REQUEST, "MEDIA_EMPTY"));
  }

  @Test
  void unknownOrInactiveUserIsUnauthorized() {
    when(identity.findActiveUserId("01GONE")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.uploadImage("01GONE", BYTES.length, source(BYTES)))
        .satisfies(e -> assertStatus(e, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED"));
    verifyNoInteractions(processor, storage);
  }

  @Test
  void storedFilesAreRemovedWhenSavingFails() {
    when(processor.process(BYTES)).thenReturn(processed());
    when(assets.saveAndFlush(any())).thenThrow(new IllegalStateException("db down"));

    assertThatThrownBy(() -> service.uploadImage(USER, BYTES.length, source(BYTES)))
        .isInstanceOf(IllegalStateException.class);

    verify(storage).deleteAll(org.mockito.ArgumentMatchers.startsWith("2026/12/"));
  }
}
