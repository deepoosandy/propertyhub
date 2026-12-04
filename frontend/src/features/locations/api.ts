import { useQuery } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { City, Locality } from '@/shared/api/types'

export function useCities() {
  return useQuery({
    queryKey: ['cities'],
    queryFn: ({ signal }) => http<City[]>('/cities', { signal }),
    staleTime: 60 * 60 * 1000,
  })
}

export function useLocalities(citySlug: string | undefined, q?: string) {
  return useQuery({
    queryKey: ['localities', citySlug, q ?? ''],
    queryFn: ({ signal }) =>
      http<Locality[]>(`/cities/${encodeURIComponent(citySlug!)}/localities`, { query: { q }, signal }),
    enabled: !!citySlug,
    staleTime: 10 * 60 * 1000,
  })
}
