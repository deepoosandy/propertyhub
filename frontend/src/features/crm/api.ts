import { keepPreviousData, useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { subscriptionKeys } from '@/features/subscription'
import { ApiError, http } from '@/shared/api/http'
import { useToast } from '@/shared/ui'
import { CRM_ERRORS } from './labels'
import type {
  CrmDashboard,
  FollowUp,
  FollowUpInput,
  FollowUpUpdate,
  Lead,
  LeadActivity,
  LeadActivityInput,
  LeadActivityPage,
  LeadDetail,
  LeadInput,
  LeadPage,
  LeadSource,
  LeadStage,
  LeadUpdate,
  PropertySummaryPage,
  SiteVisit,
  SiteVisitInput,
  SiteVisitUpdate,
} from '@/shared/api/types'

export const PAGE_SIZE = 20
const enc = encodeURIComponent

export type FollowUpDue = 'OVERDUE' | 'TODAY' | 'UPCOMING'
export interface LeadFilters {
  stage?: LeadStage
  source?: LeadSource
  city?: string
  q?: string
  followUpDue?: FollowUpDue
  sort?: 'NEXT_FOLLOW_UP' | 'LAST_ACTIVITY' | 'CREATED'
  size?: number
}

export function useDashboard() {
  return useQuery({
    queryKey: ['crm', 'dashboard'],
    queryFn: ({ signal }) => http<CrmDashboard>('/crm/dashboard', { signal }),
  })
}

/** One page of leads (dashboard sections, board columns). */
export function useLeadsPreview(filters: LeadFilters) {
  return useQuery({
    queryKey: ['crm', 'leads', 'preview', filters],
    queryFn: ({ signal }) => http<LeadPage>('/crm/leads', { query: { ...filters, size: filters.size ?? PAGE_SIZE }, signal }),
  })
}

/** Leads list with "Load more" (screens/crm.md: 20 per page, API ordering NEXT_FOLLOW_UP). */
export function useLeads(filters: LeadFilters, enabled = true) {
  return useInfiniteQuery({
    queryKey: ['crm', 'leads', 'list', filters],
    queryFn: ({ signal, pageParam }) =>
      http<LeadPage>('/crm/leads', { query: { ...filters, page: pageParam, size: PAGE_SIZE }, signal }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useLead(id: string | undefined) {
  return useQuery({
    queryKey: ['crm', 'lead', id],
    queryFn: ({ signal }) => http<LeadDetail>(`/crm/leads/${enc(id!)}`, { signal }),
    enabled: !!id,
  })
}

export function useSiteVisits(from: Date, to: Date) {
  const range = { from: from.toISOString(), to: to.toISOString() }
  return useQuery({
    queryKey: ['crm', 'visits', range],
    queryFn: ({ signal }) => http<SiteVisit[]>('/crm/site-visits', { query: range, signal }),
    placeholderData: keepPreviousData,
  })
}

/** Listings a broker can attach to a lead: own listings, or ACTIVE ones from search. */
export function usePropertyPicker(source: 'mine' | 'search', city: string | undefined, q: string) {
  return useQuery({
    queryKey: ['crm', 'property-picker', source, city, q],
    queryFn: ({ signal }) =>
      source === 'mine'
        ? http<PropertySummaryPage>('/me/properties', { query: { status: 'ACTIVE', size: 50 }, signal })
        : http<PropertySummaryPage>('/properties', { query: { city, q: q || undefined, size: 20 }, signal }),
    enabled: source === 'mine' || !!city,
  })
}

export const isConcurrent = (e: unknown) => e instanceof ApiError && e.code === 'CONCURRENT_UPDATE'
/** 409 CONCURRENT_UPDATE (lock failure, nothing written) is retryable: try once more. */
async function retryConcurrent<T>(fn: () => Promise<T>): Promise<T> {
  try {
    return await fn()
  } catch (e) {
    if (isConcurrent(e)) return fn()
    throw e
  }
}

/** Every CRM write: one automatic retry on CONCURRENT_UPDATE, then a toast (sheets show other errors inline). */
function useCrmMutation<V, R>(fn: (v: V) => Promise<R>) {
  const qc = useQueryClient()
  const toast = useToast()
  return useMutation({
    mutationFn: (v: V) => retryConcurrent(() => fn(v)),
    onError: (e) => {
      if (isConcurrent(e)) toast.show(CRM_ERRORS.CONCURRENT_UPDATE!, 'error')
    },
    // Every change can move counts, stages and timelines: refetch the CRM queries and the plan usage (open leads).
    onSettled: () => Promise.all([qc.invalidateQueries({ queryKey: ['crm'] }), qc.invalidateQueries({ queryKey: subscriptionKeys.mine() })]),
  })
}

export const useCreateLead = () => useCrmMutation((input: LeadInput) => http<Lead>('/crm/leads', { method: 'POST', body: input }))

export const useUpdateLead = () =>
  useCrmMutation(({ id, ...body }: LeadUpdate & { id: string }) =>
    http<Lead>(`/crm/leads/${enc(id)}`, { method: 'PATCH', body }),
  )

export const useArchiveLead = () =>
  useCrmMutation(({ id, archived }: { id: string; archived: boolean }) =>
    http<void>(`/crm/leads/${enc(id)}/${archived ? 'archive' : 'unarchive'}`, { method: 'POST' }),
  )

export const useLogActivity = () =>
  useCrmMutation(({ leadId, ...body }: LeadActivityInput & { leadId: string }) =>
    http<LeadActivity>(`/crm/leads/${enc(leadId)}/activities`, { method: 'POST', body }),
  )

export const useCreateFollowUp = () =>
  useCrmMutation(({ leadId, ...body }: FollowUpInput & { leadId: string }) =>
    http<FollowUp>(`/crm/leads/${enc(leadId)}/follow-ups`, { method: 'POST', body }),
  )

export const useUpdateFollowUp = () =>
  useCrmMutation(({ id, ...body }: FollowUpUpdate & { id: string }) =>
    http<FollowUp>(`/crm/follow-ups/${enc(id)}`, { method: 'PATCH', body }),
  )

export const useCreateVisit = () =>
  useCrmMutation(({ leadId, ...body }: SiteVisitInput & { leadId: string }) =>
    http<SiteVisit>(`/crm/leads/${enc(leadId)}/site-visits`, { method: 'POST', body }),
  )

export const useUpdateVisit = () =>
  useCrmMutation(({ id, ...body }: SiteVisitUpdate & { id: string }) =>
    http<SiteVisit>(`/crm/site-visits/${enc(id)}`, { method: 'PATCH', body }),
  )

/** Fire-and-forget CALL/WHATSAPP log before opening the dialer (never blocks the call). */
export function useContactLog() {
  const log = useLogActivity()
  return (leadId: string, type: 'CALL' | 'WHATSAPP') => log.mutate({ leadId, type }, { onError: () => undefined })
}

/** Older timeline entries (detail returns the newest 20): pages of 20 from page 1. */
export function useOlderActivities(leadId: string, enabled: boolean) {
  return useInfiniteQuery({
    queryKey: ['crm', 'activities', leadId],
    queryFn: ({ signal, pageParam }) =>
      http<LeadActivityPage>(`/crm/leads/${enc(leadId)}/activities`, { query: { page: pageParam, size: PAGE_SIZE }, signal }),
    initialPageParam: 1,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    enabled,
  })
}
