package com.propertyhub.crm.domain;

/** Site visit state; only SCHEDULED visits can change. */
public enum SiteVisitStatus {
  SCHEDULED,
  COMPLETED,
  CANCELLED,
  NO_SHOW
}
