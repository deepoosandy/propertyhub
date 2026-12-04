import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { Amenity, MediaAsset, PropertyDetail, PropertyInput, PropertySummaryPage, PropertyStatus } from '@/shared/api/types'

export function useAmenities() {
  return useQuery({
    queryKey: ['amenities'],
    queryFn: ({ signal }) => http<Amenity[]>('/amenities', { signal }),
    staleTime: 60 * 60 * 1000,
  })
}

export const listingApi = {
  create: (input: PropertyInput) => http<PropertyDetail>('/properties', { method: 'POST', body: input }),
  update: (id: string, input: PropertyInput) =>
    http<PropertyDetail>(`/properties/${encodeURIComponent(id)}`, { method: 'PUT', body: input }),
  upload: (file: File) => {
    const body = new FormData()
    body.append('file', file)
    return http<MediaAsset>('/media', { method: 'POST', body })
  },
  setMedia: (id: string, items: Array<{ mediaId: string; isCover: boolean }>) =>
    http<PropertyDetail>(`/properties/${encodeURIComponent(id)}/media`, { method: 'PUT', body: { items } }),
  submit: (id: string) => http<PropertyDetail>(`/properties/${encodeURIComponent(id)}/submit`, { method: 'POST' }),
  status: (id: string, action: StatusAction) =>
    http<PropertyDetail>(`/properties/${encodeURIComponent(id)}/status`, { method: 'POST', body: { action } }),
  remove: (id: string) => http<void>(`/properties/${encodeURIComponent(id)}`, { method: 'DELETE' }),
}

export type StatusAction = 'PAUSE' | 'RESUME' | 'MARK_SOLD' | 'MARK_RENTED' | 'RENEW'

export function useMyProperties(status: PropertyStatus | undefined) {
  return useQuery({
    queryKey: ['me', 'properties', status ?? 'ALL'],
    queryFn: ({ signal }) =>
      http<PropertySummaryPage>('/me/properties', { query: { status, size: 50 }, signal }),
  })
}

export function useListingAction() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: async (v: { id: string; action: StatusAction | 'SUBMIT' | 'DELETE' }): Promise<void> => {
      if (v.action === 'SUBMIT') await listingApi.submit(v.id)
      else if (v.action === 'DELETE') await listingApi.remove(v.id)
      else await listingApi.status(v.id, v.action)
    },
    onSuccess: () => qc.invalidateQueries({ queryKey: ['me', 'properties'] }),
  })
}

/** Messages for listing business-rule codes present in the contract. */
export const LISTING_ERRORS: Record<string, string> = {
  LISTING_QUOTA_EXCEEDED: "You've reached your plan's listing limit. Upgrade your plan to post more.",
}
