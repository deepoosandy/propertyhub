package com.propertyhub.media.domain;

import com.propertyhub.shared.util.Ulid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * An uploaded file. Only the derived variants are stored; mime type, size and checksum describe the
 * original upload. No optimistic-lock column (media_assets has none), so not a BaseEntity.
 */
@Entity
@Table(name = "media_assets")
@EntityListeners(AuditingEntityListener.class)
public class MediaAsset {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(
      name = "public_id",
      nullable = false,
      updatable = false,
      length = 26,
      columnDefinition = "char(26)")
  private String publicId;

  @Column(name = "owner_user_id", nullable = false, updatable = false)
  private Long ownerUserId;

  @Enumerated(EnumType.STRING)
  @Column(name = "kind", nullable = false)
  private MediaKind kind;

  @Column(name = "storage_key", nullable = false)
  private String storageKey;

  @Column(name = "mime_type", nullable = false)
  private String mimeType;

  @Column(name = "size_bytes", nullable = false)
  private long sizeBytes;

  @Column(name = "width")
  private Integer width;

  @Column(name = "height")
  private Integer height;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "variants")
  private Map<String, String> variants;

  @Column(name = "checksum_sha256", nullable = false, length = 64, columnDefinition = "char(64)")
  private String checksumSha256;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private MediaStatus status;

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected MediaAsset() {}

  private MediaAsset(
      String publicId,
      Long ownerUserId,
      MediaKind kind,
      String storageKey,
      String mimeType,
      long sizeBytes,
      String checksumSha256) {
    this.publicId = publicId;
    this.ownerUserId = ownerUserId;
    this.kind = kind;
    this.storageKey = storageKey;
    this.mimeType = mimeType;
    this.sizeBytes = sizeBytes;
    this.checksumSha256 = checksumSha256;
    this.status = MediaStatus.UPLOADED;
  }

  /** A new image whose public id was generated up front (it is part of the storage key). */
  public static MediaAsset newImage(
      String publicId,
      Long ownerUserId,
      String storageKey,
      String mimeType,
      long sizeBytes,
      String checksumSha256) {
    if (!Ulid.isValid(publicId)) {
      throw new IllegalArgumentException("publicId must be a ULID");
    }
    return new MediaAsset(
        publicId, ownerUserId, MediaKind.IMAGE, storageKey, mimeType, sizeBytes, checksumSha256);
  }

  public void markProcessed(int width, int height, Map<String, String> variantPaths) {
    this.width = width;
    this.height = height;
    this.variants = new LinkedHashMap<>(variantPaths);
    this.status = MediaStatus.PROCESSED;
  }

  public Long getId() {
    return id;
  }

  public String getPublicId() {
    return publicId;
  }

  public Long getOwnerUserId() {
    return ownerUserId;
  }

  public MediaKind getKind() {
    return kind;
  }

  public String getStorageKey() {
    return storageKey;
  }

  public String getMimeType() {
    return mimeType;
  }

  public long getSizeBytes() {
    return sizeBytes;
  }

  public Integer getWidth() {
    return width;
  }

  public Integer getHeight() {
    return height;
  }

  public Map<String, String> getVariants() {
    return variants == null ? Map.of() : Map.copyOf(variants);
  }

  public String getChecksumSha256() {
    return checksumSha256;
  }

  public MediaStatus getStatus() {
    return status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
