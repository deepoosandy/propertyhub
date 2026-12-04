package com.propertyhub.media.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, Long> {

  Optional<MediaAsset> findFirstByOwnerUserIdAndChecksumSha256AndStatus(
      Long ownerUserId, String checksumSha256, MediaStatus status);

  List<MediaAsset> findByPublicIdInAndStatus(Collection<String> publicIds, MediaStatus status);

  List<MediaAsset> findByIdInAndStatus(Collection<Long> ids, MediaStatus status);
}
