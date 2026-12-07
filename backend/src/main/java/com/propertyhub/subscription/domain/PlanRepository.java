package com.propertyhub.subscription.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlanRepository extends JpaRepository<Plan, Long> {

  Optional<Plan> findByCode(String code);

  List<Plan> findAllByOrderBySortOrderAscIdAsc();

  List<Plan> findByActiveTrueOrderBySortOrderAscIdAsc();

  List<Plan> findByActiveTrueAndAudienceOrderBySortOrderAscIdAsc(PlanAudience audience);
}
