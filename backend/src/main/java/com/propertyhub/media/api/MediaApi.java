package com.propertyhub.media.api;

import java.util.Collection;
import java.util.List;

/** Public facade of the media module: lookups of processed assets for other modules. */
public interface MediaApi {

  /** PROCESSED assets with these public ids, in no particular order; unknown ids are skipped. */
  List<MediaAssetRef> findByPublicIds(Collection<String> publicIds);

  /**
   * PROCESSED assets by internal id (e.g. ids stored in property_media), in no particular order.
   */
  List<MediaAssetRef> findByIds(Collection<Long> ids);
}
