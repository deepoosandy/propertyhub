import { useQuery } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { Plan, Subscription } from '@/shared/api/types'

export type Audience = Plan['audience']

export const subscriptionKeys = {
  plans: (audience?: Audience) => ['plans', audience ?? 'ALL'] as const,
  mine: () => ['me', 'subscription'] as const,
}

export function usePlans(audience: Audience) {
  return useQuery({
    queryKey: subscriptionKeys.plans(audience),
    queryFn: ({ signal }) => http<Plan[]>('/plans', { query: { audience }, signal, anonymous: true }),
  })
}

export const fetchMySubscription = (signal?: AbortSignal) => http<Subscription>('/me/subscription', { signal })

export function useMySubscription() {
  return useQuery({
    queryKey: subscriptionKeys.mine(),
    queryFn: ({ signal }) => fetchMySubscription(signal),
  })
}
