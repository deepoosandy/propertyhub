import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { AdminPlan, PlanUpdate } from '@/shared/api/types'

export const planKeys = { all: () => ['admin', 'plans'] as const }

export function useAdminPlans() {
  return useQuery({
    queryKey: planKeys.all(),
    queryFn: ({ signal }) => http<AdminPlan[]>('/admin/plans', { signal }),
  })
}

export function useUpdatePlan() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: ({ code, body }: { code: string; body: PlanUpdate }) =>
      http<AdminPlan>(`/admin/plans/${encodeURIComponent(code)}`, { method: 'PUT', body }),
    onSuccess: (saved) => {
      client.setQueryData<AdminPlan[]>(planKeys.all(), (list) => list?.map((p) => (p.code === saved.code ? saved : p)))
      // Public plan lists and the user's own plan may show the change.
      return Promise.all([client.invalidateQueries({ queryKey: ['plans'] }), client.invalidateQueries({ queryKey: ['me', 'subscription'] })])
    },
  })
}
