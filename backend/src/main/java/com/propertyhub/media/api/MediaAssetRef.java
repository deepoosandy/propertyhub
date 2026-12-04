package com.propertyhub.media.api;

/**
 * A processed image. {@code id} is internal (store it, never expose it); {@code ownerUserId} is the
 * uploader's internal user id, for ownership checks. Width/height are of the oriented source image.
 */
public record MediaAssetRef(
    Long id, String publicId, Long ownerUserId, MediaUrls urls, Integer width, Integer height) {}
