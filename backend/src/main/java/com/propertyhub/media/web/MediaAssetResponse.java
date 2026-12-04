package com.propertyhub.media.web;

import com.propertyhub.media.api.MediaAssetRef;

/** Contract schema {@code MediaAsset} (isCover/caption belong to a listing photo, not uploads). */
public record MediaAssetResponse(String id, Urls urls, Integer width, Integer height) {

  public record Urls(String thumb, String card, String large) {}

  static MediaAssetResponse from(MediaAssetRef ref) {
    return new MediaAssetResponse(
        ref.publicId(),
        new Urls(ref.urls().thumb(), ref.urls().card(), ref.urls().large()),
        ref.width(),
        ref.height());
  }
}
