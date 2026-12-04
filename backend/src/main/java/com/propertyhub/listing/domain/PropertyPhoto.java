package com.propertyhub.listing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Row of property_media: a media asset (media module id, no FK) placed on a listing. */
@Embeddable
public class PropertyPhoto {

  @Column(name = "media_asset_id", nullable = false)
  private Long mediaAssetId;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "is_cover", nullable = false)
  private boolean cover;

  @Column(name = "caption", length = 120)
  private String caption;

  protected PropertyPhoto() {}

  public PropertyPhoto(Long mediaAssetId, int sortOrder, boolean cover, String caption) {
    this.mediaAssetId = mediaAssetId;
    this.sortOrder = sortOrder;
    this.cover = cover;
    this.caption = caption;
  }

  public Long getMediaAssetId() {
    return mediaAssetId;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public boolean isCover() {
    return cover;
  }

  public String getCaption() {
    return caption;
  }

  /** Value equality, used to detect photo changes on live listings. */
  boolean sameAs(PropertyPhoto other) {
    return mediaAssetId.equals(other.mediaAssetId)
        && sortOrder == other.sortOrder
        && cover == other.cover
        && java.util.Objects.equals(caption, other.caption);
  }
}
