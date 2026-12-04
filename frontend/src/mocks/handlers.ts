import { delay, http, HttpResponse } from 'msw'
import type { PropertyDetail, PropertySummary } from '@/shared/api/types'
import { adminHandlers, isCityActive, isLocalityActive } from './admin'
import { authHandlers, currentUser, MOCK_OTP } from './auth'
import { cities, localities, properties } from './data'
import { canView, listingHandlers } from './listings'

export { MOCK_OTP }

const API = '/api/v1'
const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

const list = (v: string | null) => (v ? v.split(',').filter(Boolean) : [])

function toSummary(p: PropertyDetail): PropertySummary {
  const { description: _d, images: _i, amenities: _a, details: _x, poster: _p, rejectionReason: _r, expiresAt: _e, version: _v, ...summary } = p
  return summary
}

export const handlers = [
  ...authHandlers,
  ...listingHandlers,
  ...adminHandlers,

  http.get(`${API}/cities`, async () => {
    await delay()
    return HttpResponse.json(cities.filter((c) => isCityActive(c.slug!)))
  }),

  http.get(`${API}/cities/:citySlug/localities`, async ({ params, request }) => {
    const slug = params.citySlug as string
    const all = isCityActive(slug) ? localities[slug]?.filter((l) => isLocalityActive(slug, l.slug!)) : undefined
    if (!all) return problem(404, 'CITY_NOT_FOUND', 'City not found')
    const q = new URL(request.url).searchParams.get('q')?.toLowerCase()
    return HttpResponse.json(q ? all.filter((l) => l.name?.toLowerCase().startsWith(q)) : all)
  }),

  http.get(`${API}/properties`, async ({ request }) => {
    await delay()
    const s = new URL(request.url).searchParams
    const city = s.get('city')
    if (!cities.some((c) => c.slug === city)) return problem(404, 'CITY_NOT_FOUND', 'City not found')
    const types = list(s.get('propertyTypes'))
    const locs = list(s.get('localities'))
    const beds = list(s.get('bedrooms')).map(Number)
    const num = (k: string) => (s.get(k) ? Number(s.get(k)) : undefined)
    const [minP, maxP, minA, maxA] = [num('minPrice'), num('maxPrice'), num('minAreaSqft'), num('maxAreaSqft')]
    const q = s.get('q')?.toLowerCase()

    let result = properties.filter(
      (p) =>
        p.status === 'ACTIVE' &&
        p.city?.slug === city &&
        (!s.get('transactionType') || p.transactionType === s.get('transactionType')) &&
        (!types.length || types.includes(p.propertyType!)) &&
        (!locs.length || locs.includes(p.locality!.slug!)) &&
        (!beds.length || beds.includes(p.bedrooms ?? -1)) &&
        (minP === undefined || p.price! >= minP) &&
        (maxP === undefined || p.price! <= maxP) &&
        (minA === undefined || p.area!.sqft! >= minA) &&
        (maxA === undefined || p.area!.sqft! <= maxA) &&
        (!s.get('furnishing') || p.details?.furnishing === s.get('furnishing')) &&
        (!s.get('posterType') || p.posterType === s.get('posterType')) &&
        (!q || `${p.title} ${p.locality?.name}`.toLowerCase().includes(q)),
    )
    const sort = s.get('sort')
    if (sort === 'PRICE_ASC') result = [...result].sort((a, b) => a.price! - b.price!)
    if (sort === 'PRICE_DESC') result = [...result].sort((a, b) => b.price! - a.price!)
    if (sort === 'NEWEST') result = [...result].sort((a, b) => b.publishedAt!.localeCompare(a.publishedAt!))
    if (!sort || sort === 'RELEVANCE') result = [...result].sort((a, b) => Number(!!b.isFeatured) - Number(!!a.isFeatured))

    const page = num('page') ?? 0
    const size = Math.min(num('size') ?? 20, 50)
    return HttpResponse.json({
      page,
      size,
      totalItems: result.length,
      totalPages: Math.ceil(result.length / size),
      items: result.slice(page * size, page * size + size).map(toSummary),
    })
  }),

  http.get(`${API}/properties/:publicId`, async ({ params, request }) => {
    await delay()
    const p = properties.find((x) => x.id === params.publicId)
    return p && canView(request, p) ? HttpResponse.json(p) : problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
  }),

  http.post(`${API}/properties/:publicId/contact`, async ({ params, request }) => {
    await delay()
    if (!currentUser(request)) return problem(401, 'UNAUTHENTICATED', 'Login required')
    const p = properties.find((x) => x.id === params.publicId)
    return p ? HttpResponse.json({ name: p.poster?.name, phone: '+919876500000' }) : problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
  }),

  http.post(`${API}/properties/:publicId/enquiries`, async ({ params, request }) => {
    await delay()
    const body = (await request.json()) as { otpCode?: string; name?: string; message?: string }
    if (!currentUser(request) && body.otpCode !== MOCK_OTP) return problem(400, 'OTP_INVALID', 'Invalid OTP')
    const p = properties.find((x) => x.id === params.publicId)
    if (!p) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
    return HttpResponse.json(
      { id: 'mock-enquiry', property: toSummary(p), buyerName: body.name, message: body.message, channel: 'FORM', createdAt: new Date().toISOString() },
      { status: 201 },
    )
  }),
]
