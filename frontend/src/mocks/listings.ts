// Mock listing write-side for dev/tests (in-memory; resets on reload).
import { delay, http, HttpResponse } from 'msw'
import type { MediaAsset, PropertyDetail, PropertyInput, PropertyStatus, UserProfile } from '@/shared/api/types'
import { currentUser } from './auth'
import { cities, localities, properties, resetProperties, seedOwners, toSummary } from './data'
import { effectiveListingLimit } from './plans'

const API = '/api/v1'
let owners = seedOwners() // listing id → owner phone
const media = new Map<string, MediaAsset>()
let seq = 0

export const AMENITIES = [
  ['LIFT', 'Lift'], ['PARKING', 'Parking'], ['POWER_BACKUP', 'Power backup'], ['SECURITY', '24×7 Security'],
  ['GYM', 'Gym'], ['PARK', 'Park'], ['WATER_SUPPLY', '24×7 Water'], ['CCTV', 'CCTV'],
].map(([code, label]) => ({ code: code!, label: label! }))

export function resetMockListings() {
  resetProperties()
  owners = seedOwners()
  media.clear()
  seq = 0
}

const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

function owned(request: Request, id: string) {
  const user = currentUser(request)
  if (!user) return { error: problem(401, 'UNAUTHORIZED', 'Login required') }
  const p = properties.find((x) => x.id === id)
  // Contract: unknown listings and other users' listings are both 404 LISTING_NOT_FOUND.
  if (!p || owners.get(id) !== user.phone) return { error: problem(404, 'LISTING_NOT_FOUND', 'Listing not found') }
  return { p, user }
}

function apply(p: PropertyDetail, input: PropertyInput): PropertyDetail {
  const city = cities.find((c) => c.slug === input.citySlug)
  const locality = localities[input.citySlug]?.find((l) => l.slug === input.localitySlug)
  return {
    ...p,
    title: input.title,
    slug: input.title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, ''),
    description: input.description,
    transactionType: input.transactionType,
    propertyType: input.propertyType,
    price: input.price,
    area: { ...input.area, sqft: input.area.unit === 'SQFT' ? input.area.value : undefined },
    bedrooms: input.bedrooms,
    city,
    locality,
    amenities: AMENITIES.filter((a) => input.amenities?.includes(a.code)),
    details: input,
    version: (p.version ?? 0) + 1,
  }
}

// Backend Property.EDITABLE: EXPIRED, SUSPENDED, SOLD, RENTED are closed for edits.
const EDITABLE: PropertyStatus[] = ['DRAFT', 'REJECTED', 'PENDING_REVIEW', 'ACTIVE', 'PAUSED']
const COUNTED_FOR_LIMIT: PropertyStatus[] = ['PENDING_REVIEW', 'ACTIVE', 'PAUSED']

const isUnverifiedBroker = (user: UserProfile) =>
  !!user.roles?.includes('BROKER') && user.brokerProfile?.verificationStatus !== 'VERIFIED'

/** Listings under review, active or paused (the plan's maxActiveListings counts these). */
export const mockCountedListings = (phone: string) =>
  properties.filter((x) => owners.get(x.id!) === phone && COUNTED_FOR_LIMIT.includes(x.status!)).length

/** Submit / RENEW checks (backend ListingService.enterReview): broker verified, effective plan's listing limit (REQ-005). */
function reviewEntryProblem(user: UserProfile) {
  if (isUnverifiedBroker(user)) return problem(403, 'BROKER_NOT_VERIFIED', 'Broker profile not verified')
  const limit = effectiveListingLimit(user)
  if (limit !== undefined && mockCountedListings(user.phone!) >= limit)
    return HttpResponse.json({ type: 'about:blank', title: 'Listing limit reached', status: 409, code: 'LISTING_LIMIT_REACHED', limit }, { status: 409 })
  return null
}
const replace = (p: PropertyDetail, next: PropertyDetail) => {
  properties.splice(properties.indexOf(p), 1, next)
  return HttpResponse.json(next)
}

export const listingHandlers = [
  http.get(`${API}/amenities`, () => HttpResponse.json(AMENITIES)),

  http.post(`${API}/media`, async ({ request }) => {
    await delay()
    if (!currentUser(request)) return problem(401, 'UNAUTHORIZED', 'Login required')
    const file = (await request.formData()).get('file')
    if (!(file instanceof File)) return problem(400, 'VALIDATION_FAILED', 'file is required')
    const bytes = new Uint8Array(await file.arrayBuffer())
    let bin = ''
    for (const b of bytes) bin += String.fromCharCode(b)
    const url = `data:${file.type || 'image/png'};base64,${btoa(bin)}`
    const asset: MediaAsset = { id: `mock-media-${++seq}`, urls: { thumb: url, card: url, large: url } }
    media.set(asset.id!, asset)
    return HttpResponse.json(asset, { status: 201 })
  }),

  http.post(`${API}/properties`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    if (isUnverifiedBroker(user)) return problem(403, 'BROKER_NOT_VERIFIED', 'Broker profile not verified')
    const input = (await request.json()) as PropertyInput
    const id = `01JMINE${String(++seq).padStart(19, '0')}`
    const posterType = user.roles?.includes('BROKER') ? 'BROKER' : 'OWNER'
    const created = apply(
      { id, status: 'DRAFT', posterType, images: [], version: 0, poster: { name: user.fullName, type: posterType } },
      input,
    )
    properties.push(created)
    owners.set(id, user.phone!)
    return HttpResponse.json(created, { status: 201 })
  }),

  http.put(`${API}/properties/:id`, async ({ request, params }) => {
    await delay()
    const { p, error } = owned(request, params.id as string)
    if (error) return error
    const input = (await request.json()) as PropertyInput
    if (input.version === undefined) return problem(400, 'VERSION_REQUIRED', 'version is required')
    if (input.version !== p.version) return problem(409, 'VERSION_CONFLICT', 'Version mismatch')
    if (!EDITABLE.includes(p.status!)) return problem(409, 'LISTING_NOT_EDITABLE', 'Listing cannot be edited')
    return replace(p, apply(p, input))
  }),

  http.delete(`${API}/properties/:id`, ({ request, params }) => {
    const { p, error } = owned(request, params.id as string)
    if (error) return error
    properties.splice(properties.indexOf(p), 1)
    owners.delete(p.id!)
    return new HttpResponse(null, { status: 204 })
  }),

  http.put(`${API}/properties/:id/media`, async ({ request, params }) => {
    const { p, error } = owned(request, params.id as string)
    if (error) return error
    if (!EDITABLE.includes(p.status!)) return problem(409, 'LISTING_NOT_EDITABLE', 'Listing cannot be edited')
    const { items } = (await request.json()) as { items: Array<{ mediaId: string; isCover?: boolean }> }
    if (new Set(items.map((i) => i.mediaId)).size !== items.length) return problem(400, 'DUPLICATE_MEDIA', 'Duplicate media')
    if (items.filter((i) => i.isCover).length > 1) return problem(400, 'MULTIPLE_COVERS', 'Only one cover')
    const known = new Map([...media.values(), ...(p.images ?? [])].map((m) => [m.id!, m]))
    // Lenient on unknown ids (tests stub POST /media); the backend answers 422 MEDIA_NOT_OWNED.
    const images = items.map((it) => ({ id: it.mediaId, ...known.get(it.mediaId), isCover: !!it.isCover }))
    const cover = images.find((i) => i.isCover) ?? images[0]
    return replace(p, { ...p, images, coverImageUrl: cover?.urls?.card, version: (p.version ?? 0) + 1 })
  }),

  http.post(`${API}/properties/:id/submit`, async ({ request, params }) => {
    await delay()
    const { p, user, error } = owned(request, params.id as string)
    if (error) return error
    if (p.status !== 'DRAFT' && p.status !== 'REJECTED') return problem(409, 'INVALID_STATUS_TRANSITION', 'Cannot submit')
    const refused = reviewEntryProblem(user)
    if (refused) return refused
    const { rejectionReason: _r, rejectionNote: _n, ...rest } = p
    return replace(p, { ...rest, status: 'PENDING_REVIEW', version: (p.version ?? 0) + 1 })
  }),

  http.post(`${API}/properties/:id/status`, async ({ request, params }) => {
    const { p, user, error } = owned(request, params.id as string)
    if (error) return error
    const { action } = (await request.json()) as { action: string }
    // Contract transitions; RENEW: EXPIRED → PENDING_REVIEW (approval starts a new validity period).
    const rules: Record<string, [PropertyStatus[], PropertyStatus]> = {
      PAUSE: [['ACTIVE'], 'PAUSED'],
      RESUME: [['PAUSED'], 'ACTIVE'],
      MARK_SOLD: [['ACTIVE', 'PAUSED'], 'SOLD'],
      MARK_RENTED: [['ACTIVE', 'PAUSED'], 'RENTED'],
      RENEW: [['EXPIRED'], 'PENDING_REVIEW'],
    }
    const rule = rules[action]
    if (!rule) return problem(400, 'VALIDATION_FAILED', 'Unknown action')
    if (!rule[0].includes(p.status!)) return problem(409, 'INVALID_STATUS_TRANSITION', 'Not allowed in this status')
    if (action === 'RENEW') {
      const refused = reviewEntryProblem(user)
      if (refused) return refused
    }
    return replace(p, { ...p, status: rule[1], version: (p.version ?? 0) + 1 })
  }),

  http.get(`${API}/me/properties`, ({ request }) => {
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const sp = new URL(request.url).searchParams
    const status = sp.get('status')
    const page = Number(sp.get('page') ?? 0)
    const size = Number(sp.get('size') ?? 20)
    if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 50) {
      return problem(400, 'VALIDATION_FAILED', 'Invalid paging')
    }
    const mine = properties.filter((p) => owners.get(p.id!) === user.phone && (!status || p.status === status)).reverse()
    return HttpResponse.json({
      page,
      size,
      totalItems: mine.length,
      totalPages: Math.ceil(mine.length / size),
      items: mine.slice(page * size, page * size + size).map(toSummary),
    })
  }),
]

/** Poster phone of a listing (mock moderation: self-moderation check). */
export const ownerOf = (id: string) => owners.get(id)
/** Test helper: hands a seeded listing to a poster (reset with the other mock state). */
export const setMockOwner = (id: string, phone: string) => void owners.set(id, phone)

/** Public only if ACTIVE; any other status (incl. SOLD/RENTED) only for the poster and staff (contract + backend). */
export function canView(request: Request, p: PropertyDetail): boolean {
  if (p.status === 'ACTIVE') return true
  const user = currentUser(request)
  if (!user) return false
  return owners.get(p.id!) === user.phone || !!user.roles?.some((r) => r === 'MODERATOR' || r === 'ADMIN')
}

/** Rejection fields are poster/staff only and only while REJECTED (contract). */
export function viewFor(request: Request, p: PropertyDetail): PropertyDetail {
  if (p.status === 'REJECTED' && canViewPrivate(request, p)) return p
  const { rejectionReason: _r, rejectionNote: _n, ...rest } = p
  return rest
}
function canViewPrivate(request: Request, p: PropertyDetail) {
  const user = currentUser(request)
  return !!user && (owners.get(p.id!) === user.phone || !!user.roles?.some((r) => r === 'MODERATOR' || r === 'ADMIN'))
}
