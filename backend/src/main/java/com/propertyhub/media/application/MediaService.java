package com.propertyhub.media.application;

import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.media.api.MediaApi;
import com.propertyhub.media.api.MediaAssetRef;
import com.propertyhub.media.api.MediaUrls;
import com.propertyhub.media.domain.MediaAsset;
import com.propertyhub.media.domain.MediaAssetRepository;
import com.propertyhub.media.domain.MediaStatus;
import com.propertyhub.shared.util.Ulid;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.UnauthorizedException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Image uploads: validate, process synchronously into JPEG variants, store, record. Upload is
 * deliberately not one transaction: no DB connection is held while images are decoded/encoded.
 */
@Service
public class MediaService implements MediaApi {

  private static final Logger log = LoggerFactory.getLogger(MediaService.class);

  private final MediaAssetRepository assets;
  private final ImageProcessor processor;
  private final StoragePort storage;
  private final IdentityApi identity;
  private final MediaProperties properties;
  private final Clock clock;

  public MediaService(
      MediaAssetRepository assets,
      ImageProcessor processor,
      StoragePort storage,
      IdentityApi identity,
      MediaProperties properties,
      Clock clock) {
    this.assets = assets;
    this.processor = processor;
    this.storage = storage;
    this.identity = identity;
    this.properties = properties;
    this.clock = clock;
  }

  /**
   * Uploads an image for the current user. Identical bytes already uploaded by the same user return
   * the existing asset.
   */
  public MediaAssetRef uploadImage(String userPublicId, long sizeBytes, InputStreamSource content) {
    Long ownerId =
        identity
            .findActiveUserId(userPublicId)
            .orElseThrow(
                () -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
    if (sizeBytes <= 0) {
      throw new BadRequestException("MEDIA_EMPTY", "The uploaded file is empty");
    }
    long maxBytes = properties.maxFileSize().toBytes();
    if (sizeBytes > maxBytes) {
      throw tooLarge();
    }
    byte[] bytes = readAtMost(content, maxBytes);
    if (bytes.length == 0) {
      throw new BadRequestException("MEDIA_EMPTY", "The uploaded file is empty");
    }
    String checksum = sha256Hex(bytes);
    var existing =
        assets.findFirstByOwnerUserIdAndChecksumSha256AndStatus(
            ownerId, checksum, MediaStatus.PROCESSED);
    if (existing.isPresent()) {
      return toRef(existing.get());
    }

    ProcessedImage image = processor.process(bytes);
    String publicId = Ulid.generate(clock.millis());
    ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(ZoneOffset.UTC);
    String storageKey = "%04d/%02d/%s".formatted(now.getYear(), now.getMonthValue(), publicId);
    MediaAsset asset =
        MediaAsset.newImage(
            publicId, ownerId, storageKey, image.mimeType(), bytes.length, checksum);
    try {
      Map<String, String> paths = new LinkedHashMap<>();
      image
          .variants()
          .forEach((name, jpeg) -> {
            String path = storageKey + "/" + name + ".jpg";
            storage.write(path, jpeg);
            paths.put(name, path);
          });
      asset.markProcessed(image.width(), image.height(), paths);
      MediaAsset saved = assets.saveAndFlush(asset);
      log.info(
          "event=media_uploaded mediaId={} mime={} sizeBytes={}",
          publicId,
          image.mimeType(),
          bytes.length);
      return toRef(saved);
    } catch (RuntimeException e) {
      storage.deleteAll(storageKey);
      throw e;
    }
  }

  @Override
  @Transactional(readOnly = true)
  public List<MediaAssetRef> findByPublicIds(Collection<String> publicIds) {
    if (publicIds.isEmpty()) {
      return List.of();
    }
    return assets.findByPublicIdInAndStatus(publicIds, MediaStatus.PROCESSED).stream()
        .map(this::toRef)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<MediaAssetRef> findByIds(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return assets.findByIdInAndStatus(ids, MediaStatus.PROCESSED).stream()
        .map(this::toRef)
        .toList();
  }

  private MediaAssetRef toRef(MediaAsset asset) {
    Map<String, String> paths = asset.getVariants();
    MediaUrls urls =
        new MediaUrls(url(paths.get("thumb")), url(paths.get("card")), url(paths.get("large")));
    return new MediaAssetRef(
        asset.getId(),
        asset.getPublicId(),
        asset.getOwnerUserId(),
        urls,
        asset.getWidth(),
        asset.getHeight());
  }

  private String url(String path) {
    if (path == null) {
      return null;
    }
    String base = properties.publicBaseUrl();
    return base.endsWith("/") ? base + path : base + "/" + path;
  }

  /** Reads the upload, failing as soon as it exceeds the limit (the declared size may lie). */
  private byte[] readAtMost(InputStreamSource content, long maxBytes) {
    try (InputStream in = content.getInputStream()) {
      byte[] bytes = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, maxBytes + 1));
      if (bytes.length > maxBytes) {
        throw tooLarge();
      }
      return bytes;
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read upload", e);
    }
  }

  private MediaTooLargeException tooLarge() {
    return new MediaTooLargeException(
        "Images may be at most " + properties.maxFileSize().toMegabytes() + " MB");
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
