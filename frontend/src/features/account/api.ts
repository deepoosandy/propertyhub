import { useMutation, useQueryClient } from '@tanstack/react-query'
import { authApi, useAuth } from '@/features/auth'
import { subscriptionKeys } from '@/features/subscription'
import { http } from '@/shared/api/http'
import type { BrokerProfile, BrokerProfileInput } from '@/shared/api/types'

/** PUT /me/broker-profile, then refresh everything that depends on roles / verification (REQ-003 r9). */
export function useSaveBrokerProfile() {
  const qc = useQueryClient()
  const { setUser } = useAuth()
  return useMutation({
    mutationFn: (input: BrokerProfileInput) => http<BrokerProfile>('/me/broker-profile', { method: 'PUT', body: input }),
    onSuccess: async () => {
      // The save already succeeded: a failed /me refresh must not turn it into an error. Retry quietly.
      try {
        setUser(await authApi.me())
      } catch {
        void authApi.me().then(setUser, () => undefined)
      }
      await Promise.all([
        qc.invalidateQueries({ queryKey: subscriptionKeys.mine() }),
        qc.invalidateQueries({ queryKey: ['crm'] }),
      ])
    },
  })
}
