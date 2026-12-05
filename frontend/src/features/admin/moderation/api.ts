import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { AdminUserPage, ModerationDecision, PropertyStatus, PropertySummaryPage } from '@/shared/api/types'

export const QUEUE_PAGE_SIZE = 20
const enc = encodeURIComponent

export interface QueueFilter {
  status: PropertyStatus
  city?: string
  page: number
}

export function useModerationQueue(f: QueueFilter) {
  return useQuery({
    queryKey: ['admin', 'moderation', f],
    queryFn: ({ signal }) =>
      http<PropertySummaryPage>('/admin/moderation/properties', {
        query: { status: f.status, city: f.city, page: f.page, size: QUEUE_PAGE_SIZE },
        signal,
      }),
    placeholderData: (prev) => prev,
  })
}

export function useModerationDecision(publicId: string) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (d: ModerationDecision) =>
      http<void>(`/admin/moderation/properties/${enc(publicId)}/decision`, { method: 'POST', body: d }),
    onSuccess: () =>
      Promise.all([
        qc.invalidateQueries({ queryKey: ['admin', 'moderation'] }),
        qc.invalidateQueries({ queryKey: ['property', publicId] }),
        qc.invalidateQueries({ queryKey: ['search'] }),
      ]),
  })
}

export const BROKER_PAGE_SIZE = 20

export function useBrokerQueue(page: number) {
  return useQuery({
    queryKey: ['admin', 'users', 'brokers', 'PENDING', page],
    queryFn: ({ signal }) =>
      http<AdminUserPage>('/admin/users', { query: { brokerVerification: 'PENDING', page, size: BROKER_PAGE_SIZE }, signal }),
    placeholderData: (prev) => prev,
  })
}

export function useBrokerDecision() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ userId, decision }: { userId: string; decision: ModerationDecision }) =>
      http<void>(`/admin/brokers/${enc(userId)}/verification`, { method: 'POST', body: decision }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['admin', 'users'] }),
  })
}

/** Moderation Problem codes from the contract → copy. */
export const MODERATION_ERRORS: Record<string, string> = {
  SELF_MODERATION_NOT_ALLOWED: "You can't review your own listing or profile. Ask another moderator.",
  VERSION_CONFLICT: 'This listing changed since you opened it. Reload to see the latest version, then decide again.',
  INVALID_STATUS_TRANSITION: 'This decision no longer applies: the status has changed. Reload and check again.',
  REASON_CODE_REQUIRED: 'Choose a reason.',
  INVALID_REASON_CODE: 'That reason is not accepted. Choose another reason.',
  ACTION_NOT_APPLICABLE: "That action doesn't apply here.",
  LISTING_NOT_FOUND: 'This listing no longer exists.',
  BROKER_PROFILE_NOT_FOUND: 'This broker profile no longer exists.',
  FORBIDDEN: "You don't have permission for this action.",
}
