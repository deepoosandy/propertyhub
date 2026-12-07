// PUT /me/broker-profile, mirroring ProfileService.saveBrokerProfile (REQ-003 r9): saving grants BROKER;
// no profile / UNVERIFIED / REJECTED → PENDING; PENDING and VERIFIED keep their status.
import { delay, http, HttpResponse } from 'msw'
import type { BrokerProfile, BrokerProfileInput, UserProfile } from '@/shared/api/types'
import { isCityActive } from './admin'
import { currentUser, saveMockUser } from './auth'
import { cities } from './data'

const API = '/api/v1'
const problem = (status: number, code: string, title: string, extra: Record<string, unknown> = {}) =>
  HttpResponse.json({ type: 'about:blank', title, status, code, ...extra }, { status })

const LIMITS = { agencyName: 150, reraNumber: 50, officeAddress: 300, bio: 1000 } as const
const blankToUndefined = (v: string | undefined) => (v?.trim() ? v.trim() : undefined)

export const brokerProfileHandlers = [
  http.put(`${API}/me/broker-profile`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const input = (await request.json()) as BrokerProfileInput
    const errors: { field: string; code: string; message: string }[] = []
    if (!Array.isArray(input.operatingCities) || input.operatingCities.length === 0)
      errors.push({ field: 'operatingCities', code: 'SIZE', message: 'size must be at least 1' })
    for (const [field, max] of Object.entries(LIMITS)) {
      const v = input[field as keyof typeof LIMITS]
      if (v && v.length > max) errors.push({ field, code: 'SIZE', message: `size must be at most ${max}` })
    }
    if (input.yearsExperience != null && (!Number.isInteger(input.yearsExperience) || input.yearsExperience < 0))
      errors.push({ field: 'yearsExperience', code: 'MIN', message: 'must be at least 0' })
    if (errors.length) return problem(400, 'VALIDATION_FAILED', 'Validation failed', { errors })
    const slugs = [...new Set(input.operatingCities.map((c) => c.trim().toLowerCase()))]
    const unknown = slugs.find((s) => !cities.some((c) => c.slug === s) || !isCityActive(s))
    if (unknown) return problem(400, 'UNKNOWN_CITY', `Unknown city: ${unknown}`)

    const before = user.brokerProfile?.verificationStatus
    const profile: BrokerProfile = {
      agencyName: blankToUndefined(input.agencyName),
      reraNumber: blankToUndefined(input.reraNumber),
      officeAddress: blankToUndefined(input.officeAddress),
      operatingCities: slugs,
      yearsExperience: input.yearsExperience ?? undefined,
      bio: blankToUndefined(input.bio),
      verificationStatus: before === 'PENDING' || before === 'VERIFIED' ? before : 'PENDING',
    }
    const roles: UserProfile['roles'] = user.roles?.includes('BROKER') ? user.roles : [...(user.roles ?? []), 'BROKER']
    saveMockUser({ ...user, roles, brokerProfile: profile })
    return HttpResponse.json(profile)
  }),
]
