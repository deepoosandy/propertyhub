import { http } from '@/shared/api/http'
import type { AuthTokens, OtpRequestResult, UpdateProfile, UserProfile } from '@/shared/api/types'

export const authApi = {
  requestOtp: (phone10: string) =>
    http<OtpRequestResult>('/auth/otp/request', {
      method: 'POST',
      anonymous: true,
      body: { phone: `+91${phone10}`, purpose: 'LOGIN' },
    }),
  verifyOtp: (challengeId: string, code: string) =>
    http<AuthTokens>('/auth/otp/verify', {
      method: 'POST',
      anonymous: true,
      body: { challengeId, code, client: 'WEB' },
    }),
  /** Web: refresh token travels in the HttpOnly cookie, so no body. */
  refresh: () => http<AuthTokens>('/auth/refresh', { method: 'POST', anonymous: true }),
  logout: () => http<void>('/auth/logout', { method: 'POST' }),
  me: () => http<UserProfile>('/me'),
  updateMe: (input: UpdateProfile) => http<UserProfile>('/me', { method: 'PATCH', body: input }),
}
