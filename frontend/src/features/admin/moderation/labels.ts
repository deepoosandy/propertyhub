import type { ModerationDecision, PropertyStatus } from '@/shared/api/types'

export type ListingAction = Extract<ModerationDecision['action'], 'APPROVE' | 'REJECT' | 'SUSPEND' | 'REINSTATE'>

export const ACTION_LABEL: Record<ListingAction, string> = { APPROVE: 'Approve', REJECT: 'Reject', SUSPEND: 'Suspend', REINSTATE: 'Reinstate' }
export const DONE_LABEL: Record<ListingAction, string> = { APPROVE: 'Approved', REJECT: 'Rejected', SUSPEND: 'Suspended', REINSTATE: 'Reinstated' }

export const STATUS_LABEL: Record<PropertyStatus, string> = {
  DRAFT: 'Draft',
  PENDING_REVIEW: 'Pending review',
  ACTIVE: 'Live',
  PAUSED: 'Paused',
  REJECTED: 'Rejected',
  SUSPENDED: 'Suspended',
  SOLD: 'Sold',
  RENTED: 'Rented',
  EXPIRED: 'Expired',
}

/** Queue filter options (contract: DRAFT is not reviewable → 400). */
export const QUEUE_STATUSES: PropertyStatus[] = ['PENDING_REVIEW', 'ACTIVE', 'PAUSED', 'SUSPENDED', 'REJECTED', 'EXPIRED', 'SOLD', 'RENTED']
