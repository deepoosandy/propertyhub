package com.propertyhub.crm.application;

import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.subscription.api.UsageCounter;
import com.propertyhub.subscription.api.UsageMetric;
import org.springframework.stereotype.Component;

/** Open leads counted against the plan limit (not WON/LOST, not archived). */
@Component
class LeadUsageCounter implements UsageCounter {

  private final LeadRepository leads;

  LeadUsageCounter(LeadRepository leads) {
    this.leads = leads;
  }

  @Override
  public UsageMetric metric() {
    return UsageMetric.OPEN_LEADS;
  }

  @Override
  public long count(long userId) {
    return leads.countOpen(userId);
  }
}
