package com.propertyhub.moderation.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ModerationActionRepository extends JpaRepository<ModerationAction, Long> {

  List<ModerationAction> findByTargetTypeAndTargetIdOrderByIdAsc(
      TargetType targetType, Long targetId);
}
