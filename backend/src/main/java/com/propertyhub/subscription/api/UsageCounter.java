package com.propertyhub.subscription.api;

/**
 * Implemented by the module that owns the counted data (listing, crm) so subscription can show
 * usage without depending on them (keeps the module graph acyclic). One bean per metric.
 */
public interface UsageCounter {

  UsageMetric metric();

  /** Current usage of a user (internal id). */
  long count(long userId);
}
