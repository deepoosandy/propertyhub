// Mock listing write-side for dev/tests (in-memory; resets on reload).
import { delay, http, HttpResponse } from 'msw'
import type { MediaAsset, PropertyDetail, PropertyInput, PropertyStatus, PropertySummary } from '@/shared/api/types'
import { currentUser } from './auth'
import { cities, localities, properties } from './data'

const API = '/api/v1'
const owners = new Map<string, string>() // listing id → owner phone
const media = new Map<string, MediaAsset>()
let seq = 0

export const AMENITIES = [
  ['LIFT', 'Lift'], ['PARKING', 'Parking'], ['POWER_BACKUP', 'Power backup'], ['SECURITY', '24×7 Security'],
  ['GYM', 'Gym'], ['PARK', 'Park'], ['WATER_SUPPLY', '24×7 Water'], ['CCTV', 'CCTV'],
].map(([code, label]) => ({ code: code!, label: label! }))

export function resetMockListings() {
  for (const id of owners.keys()) {
    const i = properties.findIndex((p) => p.id === id)
    if (i >= 0) properties.splice(i, 1)
  }
  owners.clear()
  media.clear()
  seq = 0
}

const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

function owned(request: Request, id: string) {
  const user = currentUser(request)
  if (!user) return { error: problem(401, 'UNAUTHENTICATED', 'Login required') }
  const p = properties.find((x) => x.id === id)
  if (!p) return { error: problem(404, 'LISTING_NOT_FOUND', 'Listing not found') }
  if (owners.get(id) !== user.phone) return { error: problem(403, 'FORBIDDEN', 'Not your listing') }
  return { p }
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

const summary = (p: PropertyDetail): PropertySummary => {
  const { description: _d, images: _i, amenities: _a, details: _x, poster: _p, version: _v, ...s } = p
  return s
}

export const listingHandlers = [
  http.get(`${API}/amenities`, () => HttpResponse.json(AMENITIES)),

  http.post(`${API}/media`, async ({ request }) => {
    await delay()
    if (!currentUser(request)) return problem(401, 'UNAUTHENTICATED', 'Login required')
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
    if (!user) return problem(401, 'UNAUTHENTICATED', 'Login required')
    const input = (await request.json()) as PropertyInput
    const id = `01JMINE${String(++seq).padStart(19, '0')}`
    const created = apply(
      { id, status: 'DRAFT', posterType: 'OWNER', images: [], version: 0, poster: { name: user.fullName, type: 'OWNER' } },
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
    if (input.version !== p.version) return problem(409, 'CONFLICT', 'Version mismatch')
    const updated = apply(p, input)
    properties.splice(properties.indexOf(p), 1, updated)
    return HttpResponse.json(updated)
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
    const { items } = (await request.json()) as { items: Array<{ mediaId: string; isCover?: boolean }> }
    const images = items.map((it) => ({ ...media.get(it.mediaId), isCover: !!it.isCover }))
    const cover = images.find((i) => i.isCover) ?? images[0]
    const updated = { ...p, images, coverImageUrl: cover?.urls?.card, version: (p.version ?? 0) + 1 }
    properties.splice(properties.indexOf(p), 1, updated)
    return HttpResponse.json(updated)
  }),

  http.post(`${API}/properties/:id/submit`, async ({ request, params }) => {
    await delay()
    const { p, error } = owned(request, params.id as string)
    if (error) return error
    if (p.status !== 'DRAFT' && p.status !== 'REJECTED') return problem(422, 'INVALID_STATUS', 'Cannot submit')
    const updated = { ...p, status: 'PENDING_REVIEW' as const }
    properties.splice(properties.indexOf(p), 1, updated)
    return HttpResponse.json(updated)
  }),

  http.post(`${API}/properties/:id/status`, async ({ request, params }) => {
    const { p, error } = owned(request, params.id as string)
    if (error) return error
    const { action } = (await request.json()) as { action: string }
    const to: Record<string, PropertyStatus> = { PAUSE: 'PAUSED', RESUME: 'ACTIVE', MARK_SOLD: 'SOLD', MARK_RENTED: 'RENTED', RENEW: 'ACTIVE' }
    const updated = { ...p, status: to[action] ?? p.status }
    properties.splice(properties.indexOf(p), 1, updated)
    return HttpResponse.json(updated)
  }),

  http.get(`${API}/me/properties`, ({ request }) => {
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHENTICATED', 'Login required')
    const status = new URL(request.url).searchParams.get('status')
    const mine = properties.filter((p) => owners.get(p.id!) === user.phone && (!status || p.status === status))
    return HttpResponse.json({ page: 0, size: 50, totalItems: mine.length, totalPages: 1, items: [...mine].reverse().map(summary) })
  }),
]

/** Owners may view their own non-active listings (contract: "poster/moderator otherwise"). */
export function canView(request: Request, p: PropertyDetail): boolean {
  if (p.status === 'ACTIVE' || p.status === 'SOLD' || p.status === 'RENTED') return true
  const user = currentUser(request)
  return !!user && owners.get(p.id!) === user.phone
}
