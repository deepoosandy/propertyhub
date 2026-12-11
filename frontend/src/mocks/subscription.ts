// Mock plan endpoints (REQ-005): GET /plans, GET /me/subscription, GET /admin/plans, PUT /admin/plans/{code},
// POST /subscriptions/checkout, POST /subscriptions/checkout/{paymentId}/confirm, POST /me/properties/{id}/feature,
// POST /dev/payments/{paymentId}/simulate (local-profile-only dev endpoint; the mock acts as the simulated gateway).
// The webhook is server-to-server (Razorpay -> backend), so it has no mock.
import { delay, http, HttpResponse } from 'msw'
import type { AdminPlan, Checkout, CheckoutConfirmation, CheckoutRequest, FeatureResult, PaymentResult, PaymentSimulation, Plan, PlanUpdate, Subscription } from '@/shared/api/types'
import { currentUser } from './auth'
import { mockOpenLeadCount } from './crm'
import { properties } from './data'
import { mockCountedListings, ownerOf } from './listings'
import {
  addMockExtraListing,
  effectiveListingLimit,
  effectivePlan,
  mockGatewayKey,
  mockLaunchOfferEndsAt,
  mockPaidPlanOf,
  mockPlan,
  mockPlans,
  replaceMockPlan,
  setMockPaidPlan,
} from './plans'

const API = '/api/v1'
const problem = (status: number, code: string, title: string, extra: Record<string, unknown> = {}) =>
  HttpResponse.json({ type: 'about:blank', title, status, code, ...extra }, { status })

/** Public Plan shape: drops the admin-only members. */
function toPlan(p: AdminPlan): Plan {
  const { isActive: _a, sortOrder: _s, version: _v, ...plan } = p
  return plan
}

const isInt = (v: unknown, min: number, max = Number.MAX_SAFE_INTEGER) => typeof v === 'number' && Number.isInteger(v) && v >= min && v <= max
const optInt = (v: unknown) => v === undefined || isInt(v, 0)


const DAY = 24 * 60 * 60 * 1000
const BILLING_MONTHS = [1, 3, 12]
type User = NonNullable<ReturnType<typeof currentUser>>
const isVerifiedBroker = (u: User) => !!u.roles?.includes('BROKER') && u.brokerProfile?.verificationStatus === 'VERIFIED'

function mySubscription(user: User): Subscription {
  const { plan, source, endsAt: paidEndsAt } = effectivePlan(user)
  const offerEndsAt = mockLaunchOfferEndsAt()
  const endsAt = source === 'PAID' ? paidEndsAt : source === 'LAUNCH_OFFER' ? offerEndsAt : undefined
  const limit = effectiveListingLimit(user)
  const { maxActiveListings: _m, ...rest } = toPlan(plan)
  return {
    plan: { ...rest, ...(limit !== undefined ? { maxActiveListings: limit } : {}) },
    status: 'ACTIVE',
    source,
    ...(endsAt ? { endsAt } : {}),
    usage: {
      activeListings: mockCountedListings(user.phone!),
      openLeads: plan.crmEnabled ? mockOpenLeadCount(user.phone!) : 0,
      featuredThisMonth: featuredUses.get(monthKey(user.phone!))?.size ?? 0,
    },
    ...lastPaidOf(user, source),
  }
}

/** lastPaid: the paid plan that ended within the last 30 days, only while no paid plan runs (contract Subscription.lastPaid). */
function lastPaidOf(user: User, source: Subscription['source']): Pick<Subscription, 'lastPaid'> {
  const paid = mockPaidPlanOf(user.phone!)
  if (source === 'PAID' || !paid) return {}
  const ended = new Date(paid.endsAt).getTime()
  return ended <= Date.now() && Date.now() - ended <= 30 * DAY ? { lastPaid: { planCode: paid.code, endedAt: paid.endsAt } } : {}
}

// Calendar month in IST, like the backend's featured allowance (REQ-005 r4).
const monthKey = (phone: string) =>
  `${phone}|${new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata', year: 'numeric', month: '2-digit' }).format(new Date())}`

/** Mock price: monthly x months less the quarterly/yearly discount, rounded to the rupee (no upgrade credit in the mock). */
function price(p: AdminPlan, months: number): number {
  const pct = months === 3 ? p.quarterlyDiscountPct : months === 12 ? p.yearlyDiscountPct : 0
  return Math.round((p.pricePaise * months * (100 - pct)) / 10000) * 100
}

type MockPayment = { phone: string; planCode: string; billingMonths?: number; propertyId?: string; orderId: string; status: PaymentResult['paymentStatus'] }
/** Mock payments by paymentId (PENDING until settled; FAILED stays settleable, as on the backend). */
const payments = new Map<string, MockPayment>()

/** Switches a mock purchase on (confirm, simulated SUCCESS and the "webhook" share it); settled payments do not change. */
export function mockSettlePayment(paymentId: string) {
  const p = payments.get(paymentId)
  if (!p || p.status === 'PAID' || p.status === 'REFUND_DUE') return
  p.status = 'PAID'
  const plan = mockPlan(p.planCode)!
  if (plan.kind === 'PLAN') setMockPaidPlan(p.phone, plan.code, new Date(Date.now() + p.billingMonths! * plan.durationDays * DAY).toISOString())
  else if (plan.code === 'OWNER_EXTRA_LISTING') addMockExtraListing(p.phone)
  else if (plan.code === 'OWNER_FEATURED' && p.propertyId) featureListing(p.propertyId, plan.durationDays)
}
/** Broker featured allowance uses: phone|yyyy-mm -> listing ids. */
const featuredUses = new Map<string, Set<string>>()
let seq = 0
/** Clears mock payments and allowance uses between tests. */
export function resetMockSubscription() {
  payments.clear()
  featuredUses.clear()
}
const mockId = () => `01MOCKPAY${String(++seq).padStart(17, '0')}`

/** Features a listing for `days` from now, or from its current featured end if later. */
function featureListing(id: string, days: number): string {
  const p = properties.find((x) => x.id === id)!
  const from = Math.max(Date.now(), p.isFeatured && p.featuredUntil ? new Date(p.featuredUntil).getTime() : 0)
  const until = new Date(from + days * DAY).toISOString()
  p.isFeatured = true
  p.featuredUntil = until
  return until
}

const result = (id: string, p: MockPayment, user: User): PaymentResult => ({ paymentId: id, paymentStatus: p.status, planCode: p.planCode, subscription: mySubscription(user) })
/** The caller's own payment, else the 404 Problem. */
function ownPayment(id: string, user: User) {
  const p = payments.get(id)
  return p && p.phone === user.phone ? p : undefined
}

export const subscriptionHandlers = [
  http.get(`${API}/plans`, async ({ request }) => {
    await delay()
    const audience = new URL(request.url).searchParams.get('audience')
    if (audience && audience !== 'OWNER' && audience !== 'BROKER') return problem(400, 'VALIDATION_FAILED', 'Unknown audience')
    return HttpResponse.json(mockPlans().filter((p) => p.isActive && (!audience || p.audience === audience)).map(toPlan))
  }),

  http.get(`${API}/me/subscription`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    return HttpResponse.json(mySubscription(user))
  }),

  http.get(`${API}/admin/plans`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    if (!user.roles?.includes('ADMIN')) return problem(403, 'FORBIDDEN', 'Admin only')
    return HttpResponse.json(mockPlans())
  }),

  http.put(`${API}/admin/plans/:code`, async ({ params, request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    if (!user.roles?.includes('ADMIN')) return problem(403, 'FORBIDDEN', 'Admin only')
    const current = mockPlan(params.code as string)
    if (!current) return problem(404, 'PLAN_NOT_FOUND', 'Plan not found')
    const b = (await request.json()) as PlanUpdate
    const errors: { field: string; code: string; message: string }[] = []
    if (typeof b.name !== 'string' || !b.name.trim() || b.name.length > 60) errors.push({ field: 'name', code: 'SIZE', message: 'name must be 1-60 characters' })
    if (!isInt(b.pricePaise, 0)) errors.push({ field: 'pricePaise', code: 'MIN', message: 'pricePaise must be >= 0' })
    for (const k of ['quarterlyDiscountPct', 'yearlyDiscountPct'] as const)
      if (!isInt(b[k], 0, 90)) errors.push({ field: k, code: 'RANGE', message: `${k} must be 0-90` })
    for (const k of ['maxActiveListings', 'maxOperatingCities', 'maxOpenLeads'] as const)
      if (!optInt(b[k])) errors.push({ field: k, code: 'MIN', message: `${k} must be >= 0` })
    if (!isInt(b.featuredPerMonth, 0)) errors.push({ field: 'featuredPerMonth', code: 'MIN', message: 'featuredPerMonth must be >= 0' })
    if (!isInt(b.version, 0)) errors.push({ field: 'version', code: 'REQUIRED', message: 'version is required' })
    if (errors.length) return problem(400, 'VALIDATION_FAILED', 'Validation failed', { errors })
    if (b.version !== current.version) return problem(409, 'VERSION_CONFLICT', 'Plan changed since it was read')
    const next: AdminPlan = {
      code: current.code,
      audience: current.audience,
      kind: current.kind,
      durationDays: current.durationDays,
      sortOrder: current.sortOrder,
      name: b.name.trim(),
      pricePaise: b.pricePaise,
      quarterlyDiscountPct: b.quarterlyDiscountPct,
      yearlyDiscountPct: b.yearlyDiscountPct,
      // Absent (or null from a sloppy client) → unlimited, stored absent.
      ...(b.maxActiveListings != null ? { maxActiveListings: b.maxActiveListings } : {}),
      ...(b.maxOperatingCities != null ? { maxOperatingCities: b.maxOperatingCities } : {}),
      ...(b.maxOpenLeads != null ? { maxOpenLeads: b.maxOpenLeads } : {}),
      crmEnabled: b.crmEnabled,
      smsReminders: b.smsReminders,
      dailySummarySms: b.dailySummarySms,
      featuredPerMonth: b.featuredPerMonth,
      priorityReview: b.priorityReview,
      isActive: b.isActive,
      version: current.version + 1,
    }
    replaceMockPlan(next)
    return HttpResponse.json(next)
  }),

  http.post(`${API}/subscriptions/checkout`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const b = (await request.json()) as CheckoutRequest
    if (typeof b.planCode !== 'string' || !b.planCode.trim())
      return problem(400, 'VALIDATION_FAILED', 'Validation failed', { errors: [{ field: 'planCode', code: 'NOT_BLANK', message: 'planCode is required' }] })
    const plan = mockPlan(b.planCode)
    if (!plan || !plan.isActive) return problem(404, 'PLAN_NOT_FOUND', 'Plan not found')
    if (plan.pricePaise <= 0) return problem(422, 'PLAN_NOT_PURCHASABLE', 'Free plans cannot be bought')
    if ((plan.audience === 'BROKER') !== isVerifiedBroker(user)) return problem(403, 'PLAN_NOT_AVAILABLE', 'This plan is not available to you')
    const field = (f: string, code: string, message: string) => problem(400, 'VALIDATION_FAILED', message, { errors: [{ field: f, code, message }] })
    if (plan.kind === 'PLAN' && !BILLING_MONTHS.includes(b.billingMonths as number)) return field('billingMonths', 'BILLING_MONTHS', 'billingMonths must be 1, 3 or 12 for a plan')
    if (plan.kind === 'ADD_ON' && b.billingMonths != null) return field('billingMonths', 'BILLING_MONTHS', 'billingMonths is not allowed for an add-on')
    if (plan.code === 'OWNER_FEATURED') {
      if (!b.propertyId) return field('propertyId', 'PROPERTY_ID', 'propertyId is required for a featured boost')
      const target = properties.find((x) => x.id === b.propertyId)
      if (!target || ownerOf(b.propertyId) !== user.phone) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
      if (target.status !== 'ACTIVE') return problem(409, 'LISTING_NOT_ACTIVE', 'Only an active listing can be featured')
    } else if (b.propertyId != null) return field('propertyId', 'PROPERTY_ID', 'propertyId is only allowed for a featured boost')
    const amountPaise = plan.kind === 'PLAN' ? price(plan, b.billingMonths!) : plan.pricePaise
    const paymentId = mockId()
    const orderId = `order_mock_${paymentId}`
    payments.set(paymentId, { phone: user.phone!, planCode: plan.code, billingMonths: plan.kind === 'PLAN' ? b.billingMonths : undefined, propertyId: b.propertyId, orderId, status: 'PENDING' })
    const body: Checkout = {
      result: 'PAYMENT_REQUIRED',
      planCode: plan.code,
      ...(plan.kind === 'PLAN' ? { billingMonths: b.billingMonths } : {}),
      amountPaise,
      creditPaise: 0,
      bonusDays: 0,
      currency: 'INR',
      paymentId,
      gateway: 'RAZORPAY',
      gatewayOrderId: orderId,
      // Same key as the backend's local fake gateway: the web treats it as the simulated gateway.
      gatewayKey: mockGatewayKey(),
    }
    return HttpResponse.json(body, { status: 201 })
  }),

  // Mock: any non-empty signature for the payment's own order is accepted (the backend checks the HMAC).
  http.post(`${API}/subscriptions/checkout/:paymentId/confirm`, async ({ params, request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const b = (await request.json()) as CheckoutConfirmation
    const errors = (['razorpayPaymentId', 'razorpayOrderId', 'razorpaySignature'] as const)
      .filter((k) => typeof b[k] !== 'string' || !b[k])
      .map((k) => ({ field: k, code: 'NOT_BLANK', message: `${k} is required` }))
    if (errors.length) return problem(400, 'VALIDATION_FAILED', 'Validation failed', { errors })
    const id = params.paymentId as string
    const p = ownPayment(id, user)
    if (!p) return problem(404, 'PAYMENT_NOT_FOUND', 'Payment not found')
    if (b.razorpayOrderId !== p.orderId) return problem(400, 'PAYMENT_SIGNATURE_INVALID', 'The payment could not be verified')
    mockSettlePayment(id)
    return HttpResponse.json(result(id, p, user))
  }),

  // Read-only status poll (detects a payment settled by the webhook).
  http.get(`${API}/subscriptions/payments/:paymentId`, async ({ params, request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const id = params.paymentId as string
    const p = ownPayment(id, user)
    if (!p) return problem(404, 'PAYMENT_NOT_FOUND', 'Payment not found')
    return HttpResponse.json(result(id, p, user))
  }),

  // Dev tag: local profile only on the backend. SUCCESS settles like confirm; FAILURE leaves it unpaid.
  http.post(`${API}/dev/payments/:paymentId/simulate`, async ({ params, request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const b = (await request.json()) as Partial<PaymentSimulation>
    if (b.outcome == null)
      return problem(400, 'VALIDATION_FAILED', 'Validation failed', { errors: [{ field: 'outcome', code: 'NOT_NULL', message: 'outcome is required' }] })
    if (b.outcome !== 'SUCCESS' && b.outcome !== 'FAILURE') return problem(400, 'MALFORMED_REQUEST', 'Request body is not readable')
    const id = params.paymentId as string
    const p = ownPayment(id, user)
    if (!p) return problem(404, 'PAYMENT_NOT_FOUND', 'Payment not found')
    // FAILURE marks an unpaid payment FAILED; a later SUCCESS (or confirm) still settles it, as the backend settles
    // anything not PAID/REFUND_DUE. A settled payment is not changed.
    if (b.outcome === 'SUCCESS') mockSettlePayment(id)
    else if (p.status === 'PENDING') p.status = 'FAILED'
    return HttpResponse.json(result(id, p, user))
  }),

  http.post(`${API}/me/properties/:id/feature`, async ({ params, request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const id = params.id as string
    const target = properties.find((x) => x.id === id)
    if (!target || ownerOf(id) !== user.phone) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
    if (target.status !== 'ACTIVE') return problem(409, 'LISTING_NOT_ACTIVE', 'Only an active listing can be featured')
    const allowance = effectivePlan(user).plan.featuredPerMonth
    const key = monthKey(user.phone!)
    const used = featuredUses.get(key) ?? new Set<string>()
    if (used.has(id) && target.isFeatured) return problem(409, 'ALREADY_FEATURED', 'This listing is already featured')
    if (!used.has(id) && used.size >= allowance)
      return problem(409, 'FEATURED_LIMIT_REACHED', "Your plan's featured listings for this month are used up", { featuredPerMonth: allowance })
    used.add(id)
    featuredUses.set(key, used)
    const body: FeatureResult = { propertyId: id, featuredUntil: featureListing(id, mockPlan('OWNER_FEATURED')!.durationDays), usedThisMonth: used.size, featuredPerMonth: allowance }
    return HttpResponse.json(body)
  }),
]
