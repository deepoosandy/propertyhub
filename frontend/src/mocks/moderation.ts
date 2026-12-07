// Mock moderation + admin users (contract: /admin/moderation/*, /admin/brokers/*, /admin/users).
import { delay, http, HttpResponse } from 'msw'
import type { AdminUser, ModerationDecision, PropertyStatus, Role } from '@/shared/api/types'
import { currentUser, mockSessionUsers } from './auth'
import { properties, toSummary } from './data'
import { ownerOf } from './listings'

const API = '/api/v1'
const REASONS = ['INCOMPLETE_DETAILS', 'POOR_PHOTOS', 'DUPLICATE_LISTING', 'MISLEADING_PRICE', 'WRONG_LOCATION', 'PROHIBITED_CONTENT', 'OTHER']
const DAY = 86_400_000
const NOW = Date.UTC(2026, 11, 3)

const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

/** Mock-only bookkeeping the contract doesn't expose: verification request time and soft delete. */
interface SeedBroker {
  user: AdminUser
  verificationRequestedAt: string
  deleted?: boolean
}

function seedBrokers(): SeedBroker[] {
  const broker = (
    n: number,
    fullName: string,
    agencyName: string,
    status: 'PENDING' | 'VERIFIED',
    joinedDaysAgo: number,
    requestedDaysAgo: number,
    deleted = false,
  ): SeedBroker => ({
    verificationRequestedAt: new Date(NOW - requestedDaysAgo * DAY).toISOString(),
    deleted,
    user: {
      id: `mock-broker-${n}`,
      fullName,
      phone: `+91981000000${n}`,
      roles: ['USER', 'BROKER'],
      active: true,
      createdAt: new Date(NOW - joinedDaysAgo * DAY).toISOString(),
      brokerProfile: {
        agencyName,
        reraNumber: `UPRERAAGT1000${n}`,
        officeAddress: 'Hazratganj, Lucknow',
        operatingCities: ['lucknow'],
        yearsExperience: n + 2,
        verificationStatus: status,
      },
    },
  })
  // Joined order differs from request order on purpose: PENDING sorts by request time, oldest first.
  return [
    broker(1, 'Vikas Mishra', 'Mishra Estates', 'PENDING', 2, 6),
    broker(2, 'Sana Khan', 'Awadh Homes', 'PENDING', 30, 3),
    broker(3, 'Rohit Gupta', 'Gupta Realty', 'VERIFIED', 40, 35),
    broker(4, 'Deleted Broker', 'Gone Estates', 'PENDING', 50, 9, true),
  ]
}
/** The seeded SUSPENDED listing (data.ts #57) was PAUSED before its suspension. */
const SUSPENDED_SEED_ID = `01JPROP${'57'.padStart(19, '0')}`
let brokers = seedBrokers()
/** Listing id → status before SUSPEND (backend Property.statusBeforeSuspension). */
const seedSuspendedFrom = () => new Map<string, PropertyStatus>([[SUSPENDED_SEED_ID, 'PAUSED']])
let suspendedFrom = seedSuspendedFrom()
export function resetMockModeration() {
  brokers = seedBrokers()
  suspendedFrom = seedSuspendedFrom()
}

function staff(request: Request, roles: Role[]) {
  const user = currentUser(request)
  if (!user) return { error: problem(401, 'UNAUTHORIZED', 'Login required') }
  if (!user.roles?.some((r) => roles.includes(r))) return { error: problem(403, 'FORBIDDEN', 'Not allowed') }
  return { user }
}

const page = <T,>(all: T[], request: Request) => {
  const sp = new URL(request.url).searchParams
  const p = Number(sp.get('page') ?? 0)
  const size = Math.min(Number(sp.get('size') ?? 20), 50)
  return { page: p, size, totalItems: all.length, totalPages: Math.ceil(all.length / size), items: all.slice(p * size, p * size + size) }
}

export const moderationHandlers = [
  http.get(`${API}/admin/moderation/properties`, async ({ request }) => {
    await delay()
    const { error } = staff(request, ['MODERATOR', 'ADMIN'])
    if (error) return error
    const sp = new URL(request.url).searchParams
    const status = (sp.get('status') ?? 'PENDING_REVIEW') as PropertyStatus
    if (status === 'DRAFT') return problem(400, 'VALIDATION_FAILED', 'DRAFT is not reviewable')
    const city = sp.get('city')
    // Seed order stands in for "oldest submitted first".
    const all = properties.filter((p) => p.status === status && (!city || p.city?.slug === city)).map(toSummary)
    return HttpResponse.json(page(all, request))
  }),

  http.post(`${API}/admin/moderation/properties/:id/decision`, async ({ request, params }) => {
    await delay()
    const { user, error } = staff(request, ['MODERATOR', 'ADMIN'])
    if (error) return error
    const p = properties.find((x) => x.id === params.id)
    if (!p) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
    const d = (await request.json()) as ModerationDecision
    if (ownerOf(p.id!) === user.phone) return problem(403, 'SELF_MODERATION_NOT_ALLOWED', 'You posted this listing')
    if (d.version !== undefined && d.version !== p.version) return problem(409, 'VERSION_CONFLICT', 'Listing changed')
    if ((d.action === 'REJECT' || d.action === 'SUSPEND') && !d.reasonCode) return problem(400, 'REASON_CODE_REQUIRED', 'Reason required')
    if (d.reasonCode && !REASONS.includes(d.reasonCode)) return problem(400, 'INVALID_REASON_CODE', 'Unknown reason')
    const rules: Partial<Record<ModerationDecision['action'], [PropertyStatus[], PropertyStatus]>> = {
      APPROVE: [['PENDING_REVIEW'], 'ACTIVE'],
      REJECT: [['PENDING_REVIEW'], 'REJECTED'],
      SUSPEND: [['ACTIVE', 'PAUSED'], 'SUSPENDED'],
      REINSTATE: [['SUSPENDED'], 'ACTIVE'],
    }
    const rule = rules[d.action]
    if (!rule) return problem(400, 'ACTION_NOT_APPLICABLE', 'Not applicable')
    if (!rule[0].includes(p.status!)) return problem(409, 'INVALID_STATUS_TRANSITION', 'Not allowed in this status')
    const { rejectionReason: _r, rejectionNote: _n, ...rest } = p
    let status = rule[1]
    if (d.action === 'SUSPEND') suspendedFrom.set(p.id!, p.status!)
    if (d.action === 'REINSTATE') {
      // Back to ACTIVE or PAUSED as before the suspension (seeded ones: ACTIVE), or EXPIRED once expiresAt passed.
      const valid = !p.expiresAt || Date.parse(p.expiresAt) > Date.now()
      status = valid ? (suspendedFrom.get(p.id!) ?? 'ACTIVE') : 'EXPIRED'
      suspendedFrom.delete(p.id!)
    }
    const next = {
      ...rest,
      status,
      version: (p.version ?? 0) + 1,
      ...(d.action === 'APPROVE' && { publishedAt: new Date().toISOString(), expiresAt: new Date(Date.now() + 90 * DAY).toISOString() }),
      ...(d.action === 'REJECT' && { rejectionReason: d.reasonCode, rejectionNote: d.note }),
    }
    properties.splice(properties.indexOf(p), 1, next)
    return new HttpResponse(null, { status: 200 })
  }),

  http.get(`${API}/admin/users`, async ({ request }) => {
    await delay()
    const { error } = staff(request, ['MODERATOR', 'ADMIN'])
    if (error) return error
    const sp = new URL(request.url).searchParams
    const rawQ = sp.get('q')
    const q = rawQ?.trim().toLowerCase()
    if (rawQ !== null && (q?.length ?? 0) < 3) {
      return HttpResponse.json(
        { type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED', errors: [{ field: 'q', code: 'SIZE', message: 'q must have at least 3 non-blank characters' }] },
        { status: 400 },
      )
    }
    const role = sp.get('role')
    const bv = sp.get('brokerVerification')
    const session: SeedBroker[] = mockSessionUsers().map((u) => ({
      user: { ...u, active: true, createdAt: new Date(NOW).toISOString() },
      verificationRequestedAt: new Date(NOW).toISOString(),
    }))
    const match = (u: AdminUser) =>
      (!q || !!u.fullName?.toLowerCase().includes(q) || !!u.phone?.endsWith(q)) &&
      (!role || !!u.roles?.includes(role as Role)) &&
      (!bv || (u.brokerProfile?.verificationStatus ?? 'UNVERIFIED') === bv)
    const rows = [...session, ...brokers].filter((r) => !r.deleted && match(r.user))
    // PENDING: oldest verification request first; otherwise newest user first.
    rows.sort((a, b) =>
      bv === 'PENDING'
        ? a.verificationRequestedAt.localeCompare(b.verificationRequestedAt)
        : b.user.createdAt!.localeCompare(a.user.createdAt!),
    )
    return HttpResponse.json(page(rows.map((r) => r.user), request))
  }),

  http.post(`${API}/admin/brokers/:id/verification`, async ({ request, params }) => {
    await delay()
    const { user, error } = staff(request, ['ADMIN'])
    if (error) return error
    const row = brokers.find((x) => x.user.id === params.id && !x.deleted)
    const b = row?.user
    if (!b?.brokerProfile) return problem(404, 'BROKER_PROFILE_NOT_FOUND', 'Broker profile not found')
    if (b.id === user.id) return problem(403, 'SELF_MODERATION_NOT_ALLOWED', 'Own profile')
    const d = (await request.json()) as ModerationDecision
    if (d.action !== 'VERIFY' && d.action !== 'REJECT') return problem(400, 'ACTION_NOT_APPLICABLE', 'Not applicable')
    if (d.action === 'REJECT' && !d.reasonCode?.trim()) return problem(400, 'REASON_CODE_REQUIRED', 'Reason required')
    const current = b.brokerProfile.verificationStatus
    const target = d.action === 'VERIFY' ? 'VERIFIED' : 'REJECTED'
    if (current === target) return problem(409, 'INVALID_STATUS_TRANSITION', `Already ${target}`)
    b.brokerProfile = { ...b.brokerProfile, verificationStatus: target }
    // REQ-003 r9: a rejected applicant goes back to being a normal user (owner).
    if (target === 'REJECTED') b.roles = (b.roles ?? []).filter((r) => r !== 'BROKER')
    return new HttpResponse(null, { status: 200 })
  }),
]

