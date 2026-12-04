import { useMutation, useQuery } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { PropertyDetail } from '@/shared/api/types'

export function useProperty(publicId: string | undefined) {
  return useQuery({
    queryKey: ['property', publicId],
    queryFn: ({ signal }) => http<PropertyDetail>(`/properties/${encodeURIComponent(publicId!)}`, { signal }),
    enabled: !!publicId,
  })
}

export interface PosterContact {
  name?: string
  phone?: string
}

/** Reveals poster contact (logged-in only per contract). */
export function useRevealContact(publicId: string) {
  return useMutation({
    mutationFn: () => http<PosterContact>(`/properties/${encodeURIComponent(publicId)}/contact`, { method: 'POST' }),
  })
}
