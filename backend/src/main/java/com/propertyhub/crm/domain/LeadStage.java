package com.propertyhub.crm.domain;

/** Lead pipeline stage (architecture.md §3.4). */
public enum LeadStage {
  NEW,
  CONTACTED,
  SITE_VISIT_SCHEDULED,
  NEGOTIATION,
  WON,
  LOST
}
