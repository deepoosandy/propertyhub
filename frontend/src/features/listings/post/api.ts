import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { subscriptionKeys } from '@/features/subscription'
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
    onSuccess: (_d, v) =>
      Promise.all([
        qc.invalidateQueries({ queryKey: ['me', 'properties'] }),
        qc.invalidateQueries({ queryKey: ['property', v.id] }),
        // Plan usage counts listings under review, active or paused.
        qc.invalidateQueries({ queryKey: subscriptionKeys.mine() }),
      ]),
  })
}

/** Messages for listing Problem codes from the contract (create, update, submit, status, media). */
export const LISTING_ERRORS: Record<string, string> = {
  LISTING_QUOTA_EXCEEDED: "You've reached your plan's listing limit. Upgrade your plan to post more.",
  // Shown with the plan limit and a pricing link via PlanLimitMessage (features/subscription); this is the plain-text fallback.
  LISTING_LIMIT_REACHED: "You've reached your plan's limit of active listings.",
  BROKER_NOT_VERIFIED: 'Your broker profile is awaiting verification. You can post once our team verifies it.',
  VERSION_CONFLICT: 'This listing was changed elsewhere. Reload the page and try again.',
  LISTING_NOT_EDITABLE: "This listing can't be edited in its current status.",
  INVALID_STATUS_TRANSITION: "That action isn't possible in the listing's current status. Refresh and try again.",
  LISTING_NOT_FOUND: 'This listing no longer exists.',
  CITY_NOT_FOUND: 'That city is not available. Choose another city.',
  LOCALITY_NOT_FOUND: 'That locality is not available. Choose another locality.',
  AREA_UNIT_NOT_SUPPORTED: "That area unit isn't used in this city. Choose another unit.",
  AREA_OUT_OF_RANGE: 'The area looks out of range. Check the value and unit.',
  INVALID_AMENITY: 'One of the amenities is no longer offered. Review the amenities and try again.',
  INVALID_ATTRIBUTES: 'Some extra details are invalid. Review them and try again.',
  DUPLICATE_MEDIA: 'The same photo was added twice. Remove the duplicate.',
  MULTIPLE_COVERS: 'Choose only one cover photo.',
  MEDIA_NOT_OWNED: 'A photo could not be attached. Remove it and upload it again.',
}

/** POST /media Problem codes. */
export const MEDIA_ERRORS: Record<string, string> = {
  MEDIA_EMPTY: 'the file is empty.',
  MEDIA_INVALID_IMAGE: "this file isn't a readable image.",
  MEDIA_TOO_LARGE: 'larger than 10 MB or too many pixels.',
  MEDIA_UNSUPPORTED_TYPE: 'use JPG, PNG or WebP (HEIC is not supported).',
  MEDIA_RATE_LIMITED: 'too many uploads right now. Wait a while and try again.',
  MEDIA_BUSY: 'the server is busy. Try this photo again.',
}
