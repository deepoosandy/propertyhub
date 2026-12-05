import type { LeadSource, LeadStage, PropertyType, SiteVisit, FollowUp } from '@/shared/api/types'

export const STAGES: LeadStage[] = ['NEW', 'CONTACTED', 'SITE_VISIT_SCHEDULED', 'NEGOTIATION', 'WON', 'LOST']

export const STAGE_LABEL: Record<LeadStage, string> = {
  NEW: 'New',
  CONTACTED: 'Contacted',
  SITE_VISIT_SCHEDULED: 'Visit scheduled',
  NEGOTIATION: 'Negotiation',
  WON: 'Won',
  LOST: 'Lost',
}

export const SOURCE_LABEL: Record<LeadSource, string> = {
  ENQUIRY: 'Enquiry',
  MANUAL: 'Manual',
  REFERRAL: 'Referral',
  WALK_IN: 'Walk-in',
}
/** Sources a broker can pick for a manual lead (ENQUIRY is set by the system). */
export const MANUAL_SOURCES = ['MANUAL', 'REFERRAL', 'WALK_IN'] as const

/**
 * Lost reason codes from the contract (LeadUpdate.lostReason). They mirror the server config
 * `app.crm.lost-reasons`: keep both in sync. Labels are ours.
 */
export const LOST_REASONS = [
  ['BUDGET_MISMATCH', "Budget doesn't match"],
  ['BOUGHT_ELSEWHERE', 'Bought or rented elsewhere'],
  ['NOT_INTERESTED', 'No longer interested'],
  ['NOT_REACHABLE', "Couldn't reach them"],
  ['LOCATION_MISMATCH', "Location doesn't suit"],
  ['OTHER', 'Other'],
] as const
export const lostReasonLabel = (code: string | undefined) =>
  LOST_REASONS.find(([c]) => c === code)?.[1] ?? (code ? 'Other' : '')

export const FOLLOW_UP_STATUS_LABEL: Record<FollowUp['status'], string> = {
  PENDING: 'Pending',
  DONE: 'Done',
  MISSED: 'Missed',
  CANCELLED: 'Cancelled',
}
export const VISIT_STATUS_LABEL: Record<SiteVisit['status'], string> = {
  SCHEDULED: 'Scheduled',
  COMPLETED: 'Completed',
  CANCELLED: 'Cancelled',
  NO_SHOW: 'No-show',
}

export const PROPERTY_TYPE_SHORT: Partial<Record<PropertyType, string>> = {
  APARTMENT: 'Flat',
  INDEPENDENT_HOUSE: 'House',
  BUILDER_FLOOR: 'Floor',
}

/** Problem `code` → message for CRM screens (flows/crm.md). */
export const CRM_ERRORS: Record<string, string> = {
  LEAD_NOT_FOUND: 'This lead no longer exists.',
  FOLLOW_UP_NOT_FOUND: 'This follow-up no longer exists.',
  SITE_VISIT_NOT_FOUND: 'This site visit no longer exists.',
  LEAD_DUPLICATE: 'You already have a lead for this number.',
  VERSION_CONFLICT: 'This lead changed elsewhere. Reloaded with the latest details.',
  CONCURRENT_UPDATE: 'Someone updated this at the same moment. Please try again.',
  LOST_REASON_REQUIRED: 'Tell us why this lead was lost.',
  INVALID_LOST_REASON: 'Pick a reason from the list.',
  LEAD_ARCHIVED: 'This lead is archived. Restore it to make changes.',
  FOLLOW_UP_CLOSED: 'This follow-up was already updated. Refreshing.',
  SITE_VISIT_CLOSED: 'This visit was already updated. Refreshing.',
  TIME_IN_PAST: 'Pick a time in the future.',
  INVALID_PHONE: 'Enter a 10-digit mobile number.',
  CITY_NOT_FOUND: 'Pick a city from the list.',
  CITY_NOT_SERVED: "That city isn't one of your operating cities.",
  PROPERTY_NOT_ALLOWED: "This listing can't be added. Pick an active listing, one of your own, or one the buyer enquired about.",
  ACTIVITY_BODY_REQUIRED: 'Write a note first.',
  INVALID_RANGE: 'That date range is too long.',
  INVALID_UPDATE: "That change isn't allowed. Refresh and try again.",
}

export const CRM_FIELD_LABELS: Record<string, string> = {
  contactName: 'Name',
  contactPhone: 'Mobile number',
  contactEmail: 'Email',
  dueAt: 'Date and time',
  scheduledAt: 'Date and time',
  outcomeNote: 'Outcome',
  feedbackRating: 'Rating',
  lostNote: 'Note',
  'requirement.budgetMin': 'Minimum budget',
  'requirement.budgetMax': 'Maximum budget',
}
