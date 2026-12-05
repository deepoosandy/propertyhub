package com.propertyhub.crm.domain;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeadActivityRepository extends JpaRepository<LeadActivity, Long> {

  /** Timeline, sorted by the pageable (ix_lead_activities_lead_created). */
  Page<LeadActivity> findByLeadId(Long leadId, Pageable pageable);

  List<LeadActivity> findByLeadIdOrderByCreatedAtDescIdDesc(Long leadId, Pageable limit);
}
