import { useMutation, useQuery, useQueryClient, type InfiniteData } from '@tanstack/react-query'
import { useAuth } from '@/features/auth'
import { http } from '@/shared/api/http'
import type { PropertyDetail, PropertySummaryPage } from '@/shared/api/types'

export const SHORTLIST_PAGE_SIZE = 20
const enc = encodeURIComponent

export const SHORTLIST_ERRORS: Record<string, string> = {
  SHORTLIST_FULL: 'Your saved list is full. Remove a few properties to save new ones.',
  LISTING_NOT_FOUND: 'This property is no longer available to save.',
}

export function useShortlist(page: number) {
  const { status } = useAuth()
  return useQuery({
    queryKey: ['me', 'shortlist', page],
    queryFn: ({ signal }) => http<PropertySummaryPage>('/me/shortlist', { query: { page, size: SHORTLIST_PAGE_SIZE }, signal }),
    enabled: status === 'authenticated',
    placeholderData: (prev) => prev,
  })
}

/** Saved-count for the header badge: one tiny request (size=1) reading totalItems. */
export function useShortlistCount() {
  const { status } = useAuth()
  const q = useQuery({
    queryKey: ['me', 'shortlist', 'count'],
    queryFn: ({ signal }) => http<PropertySummaryPage>('/me/shortlist', { query: { page: 0, size: 1 }, signal }),
    enabled: status === 'authenticated',
  })
  return status === 'authenticated' ? q.data?.totalItems : undefined
}

/** PUT/DELETE /me/shortlist/{id}; patches cached search pages and the details page in place. */
export function useToggleShortlist() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, save }: { id: string; save: boolean }) =>
      http<void>(`/me/shortlist/${enc(id)}`, { method: save ? 'PUT' : 'DELETE' }),
    onSuccess: async (_d, { id, save }) => {
      qc.setQueriesData<InfiniteData<PropertySummaryPage>>({ queryKey: ['search'] }, (data) =>
        data && {
          ...data,
          pages: data.pages.map((pg) => ({
            ...pg,
            items: pg.items?.map((it) => (it.id === id ? { ...it, isShortlisted: save } : it)),
          })),
        },
      )
      qc.setQueryData<PropertyDetail>(['property', id], (p) => p && { ...p, isShortlisted: save })
      await qc.invalidateQueries({ queryKey: ['me', 'shortlist'] })
    },
  })
}
