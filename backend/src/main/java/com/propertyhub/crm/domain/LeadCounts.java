package com.propertyhub.crm.domain;

/** Dashboard counts over an owner's live leads (by next follow-up / creation time). */
public record LeadCounts(long overdueFollowUps, long followUpsDueToday, long newLeads) {}
