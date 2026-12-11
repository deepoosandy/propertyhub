// Mock plan catalogue (REQ-005 seed, migration V202612052000) and the effective-plan rule of GET /me/subscription.
import type { AdminPlan, UserProfile } from '@/shared/api/types'

type Seed = Omit<AdminPlan, 'isActive' | 'version'>
const base = { quarterlyDiscountPct: 0, yearlyDiscountPct: 0, crmEnabled: false, smsReminders: false, dailySummarySms: false, featuredPerMonth: 0, priorityReview: false }

// Unlimited limits are absent (never null), as in the API.
const SEED: Seed[] = [
  { ...base, code: 'OWNER_FREE', audience: 'OWNER', kind: 'PLAN', name: 'Free', pricePaise: 0, durationDays: 90, maxActiveListings: 1, sortOrder: 10 },
  { ...base, code: 'OWNER_EXTRA_LISTING', audience: 'OWNER', kind: 'ADD_ON', name: 'Extra listing', pricePaise: 29900, durationDays: 90, maxActiveListings: 1, sortOrder: 20 },
  { ...base, code: 'OWNER_FEATURED', audience: 'OWNER', kind: 'ADD_ON', name: 'Featured boost', pricePaise: 19900, durationDays: 15, sortOrder: 30 },
  { ...base, code: 'BROKER_STARTER', audience: 'BROKER', kind: 'PLAN', name: 'Starter', pricePaise: 0, durationDays: 30, maxActiveListings: 5, maxOperatingCities: 1, maxOpenLeads: 50, crmEnabled: true, sortOrder: 40 },
  { ...base, code: 'BROKER_PRO', audience: 'BROKER', kind: 'PLAN', name: 'Pro', pricePaise: 99900, durationDays: 30, quarterlyDiscountPct: 10, yearlyDiscountPct: 20, maxActiveListings: 25, maxOperatingCities: 3, crmEnabled: true, smsReminders: true, dailySummarySms: true, featuredPerMonth: 2, sortOrder: 50 },
  { ...base, code: 'BROKER_BUSINESS', audience: 'BROKER', kind: 'PLAN', name: 'Business', pricePaise: 249900, durationDays: 30, quarterlyDiscountPct: 10, yearlyDiscountPct: 20, maxActiveListings: 75, crmEnabled: true, smsReminders: true, dailySummarySms: true, featuredPerMonth: 6, priorityReview: true, sortOrder: 60 },
]

const fresh = (): AdminPlan[] => SEED.map((p) => ({ ...p, isActive: true, version: 0 }))
let plans = fresh()

/** Launch offer (backend configuration): ON by default with no end date, as before the public launch date is set. */
let launchOffer: { running: boolean; endsAt?: string } = { running: true }
/** Mock toggle: OFF → verified brokers fall back to BROKER_STARTER; `endsAt` mimics a set public launch date. */
export function setMockLaunchOffer(running: boolean, endsAt?: string) {
  launchOffer = { running, endsAt }
}
export const mockLaunchOfferEndsAt = () => (launchOffer.running ? launchOffer.endsAt : undefined)

/** Paid plans bought through the mock checkout, by user phone (contract source PAID). */
const paidPlans = new Map<string, { code: string; endsAt: string }>()
export function setMockPaidPlan(phone: string, code: string, endsAt: string) {
  paidPlans.set(phone, { code, endsAt })
}
/** Extra listing slots bought through the mock checkout, by user phone. */
const extraListings = new Map<string, number>()
export function addMockExtraListing(phone: string) {
  extraListings.set(phone, (extraListings.get(phone) ?? 0) + 1)
}
/** The paid plan bought in the mock (running or ended), for lastPaid. */
export const mockPaidPlanOf = (phone: string) => paidPlans.get(phone)
export const mockExtraListings = (phone: string) => extraListings.get(phone) ?? 0

/** Razorpay key the mock checkout returns: the local fake gateway by default; tests set a real-looking key to exercise Razorpay Checkout. */
const FAKE_KEY = 'rzp_test_fake'
let gatewayKey = FAKE_KEY
export const mockGatewayKey = () => gatewayKey
export function setMockGatewayKey(key: string) {
  gatewayKey = key
}

export function resetMockPlans() {
  plans = fresh()
  gatewayKey = FAKE_KEY
  launchOffer = { running: true }
  paidPlans.clear()
  extraListings.clear()
}
export const mockPlans = (): AdminPlan[] => [...plans].sort((a, b) => a.sortOrder - b.sortOrder)
export const mockPlan = (code: string) => plans.find((p) => p.code === code)
export function replaceMockPlan(next: AdminPlan) {
  plans = plans.map((p) => (p.code === next.code ? next : p))
}

const isVerifiedBroker = (user: UserProfile) => !!user.roles?.includes('BROKER') && user.brokerProfile?.verificationStatus === 'VERIFIED'

/** Effective plan: a paid plan bought in the mock wins; else verified brokers on Pro while the launch offer runs, else Starter; others on Owner Free. */
export function effectivePlan(user: UserProfile): { plan: AdminPlan; source: 'FREE' | 'LAUNCH_OFFER' | 'PAID'; endsAt?: string } {
  const paid = user.phone ? paidPlans.get(user.phone) : undefined
  if (paid && new Date(paid.endsAt) > new Date()) return { plan: mockPlan(paid.code)!, source: 'PAID', endsAt: paid.endsAt }
  if (!isVerifiedBroker(user)) return { plan: mockPlan('OWNER_FREE')!, source: 'FREE' }
  return launchOffer.running ? { plan: mockPlan('BROKER_PRO')!, source: 'LAUNCH_OFFER' } : { plan: mockPlan('BROKER_STARTER')!, source: 'FREE' }
}

/** Effective active-listing limit: the plan's, plus one slot per extra listing bought by a non-broker (backend EntitlementService). */
export function effectiveListingLimit(user: UserProfile): number | undefined {
  const limit = effectivePlan(user).plan.maxActiveListings
  if (limit === undefined) return undefined
  return limit + (isVerifiedBroker(user) ? 0 : mockExtraListings(user.phone ?? ''))
}
