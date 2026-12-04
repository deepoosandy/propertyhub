import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { ActiveToggle, AdminCity, AdminLocality } from '@/shared/api/types'

export const adminKeys = {
  all: ['admin'] as const,
  cities: () => ['admin', 'cities'] as const,
  localities: (citySlug: string) => ['admin', 'cities', citySlug, 'localities'] as const,
}

const enc = encodeURIComponent

export function useAdminCities() {
  return useQuery({
    queryKey: adminKeys.cities(),
    queryFn: ({ signal }) => http<AdminCity[]>('/admin/cities', { signal }),
  })
}

export function useAdminLocalities(citySlug: string | undefined) {
  return useQuery({
    queryKey: adminKeys.localities(citySlug ?? ''),
    queryFn: ({ signal }) => http<AdminLocality[]>(`/admin/cities/${enc(citySlug!)}/localities`, { signal }),
    enabled: !!citySlug,
  })
}

// Admin data plus the public city/locality lookups, so pickers reflect the change.
function invalidateLocations(client: QueryClient) {
  return Promise.all([
    client.invalidateQueries({ queryKey: adminKeys.all }),
    client.invalidateQueries({ queryKey: ['cities'] }),
    client.invalidateQueries({ queryKey: ['localities'] }),
  ])
}

export function useToggleCity() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: ({ citySlug, active }: { citySlug: string } & ActiveToggle) =>
      http<AdminCity>(`/admin/cities/${enc(citySlug)}`, { method: 'PATCH', body: { active } satisfies ActiveToggle }),
    onMutate: async ({ citySlug, active }) => {
      await client.cancelQueries({ queryKey: adminKeys.cities() })
      const previous = client.getQueryData<AdminCity[]>(adminKeys.cities())
      client.setQueryData<AdminCity[]>(adminKeys.cities(), (list) =>
        list?.map((c) => (c.slug === citySlug ? { ...c, active } : c)),
      )
      return { previous }
    },
    onError: (_e, _vars, ctx) => {
      if (ctx?.previous) client.setQueryData(adminKeys.cities(), ctx.previous)
    },
    onSettled: () => invalidateLocations(client),
  })
}

export function useToggleLocality() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: ({ citySlug, localitySlug, active }: { citySlug: string; localitySlug: string } & ActiveToggle) =>
      http<AdminLocality>(`/admin/cities/${enc(citySlug)}/localities/${enc(localitySlug)}`, {
        method: 'PATCH',
        body: { active } satisfies ActiveToggle,
      }),
    onMutate: async ({ citySlug, localitySlug, active }) => {
      const key = adminKeys.localities(citySlug)
      await client.cancelQueries({ queryKey: key })
      const previous = client.getQueryData<AdminLocality[]>(key)
      client.setQueryData<AdminLocality[]>(key, (list) =>
        list?.map((l) => (l.slug === localitySlug ? { ...l, active } : l)),
      )
      return { previous }
    },
    onError: (_e, { citySlug }, ctx) => {
      if (ctx?.previous) client.setQueryData(adminKeys.localities(citySlug), ctx.previous)
    },
    onSettled: () => invalidateLocations(client),
  })
}
