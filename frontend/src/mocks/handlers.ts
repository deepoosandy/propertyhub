import { delay, http, HttpResponse } from 'msw'
import type { PropertyDetail } from '@/shared/api/types'
import { adminHandlers, isCityActive, isLocalityActive } from './admin'
import { authHandlers, MOCK_OTP } from './auth'
import { brokerProfileHandlers } from './brokerProfile'
import { cities, localities, properties, toSummary } from './data'
import { canView, listingHandlers, viewFor } from './listings'
import { crmHandlers } from './crm'
import { enquiryHandlers } from './enquiries'
import { moderationHandlers } from './moderation'
import { notificationHandlers } from './notifications'
import { shortlistHandlers, withShortlist } from './shortlist'
import { subscriptionHandlers } from './subscription'
import { unbuiltHandlers } from './unbuilt'

export { MOCK_OTP }

const API = '/api/v1'
const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

const list = (v: string | null) => (v ? v.split(',').filter(Boolean) : [])

type FieldError = { field: string; code: string; message: string }
const validationFailed = (errors: FieldError[]) =>
  HttpResponse.json({ type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED', errors }, { status: 400 })
const PROPERTY_TYPES = ['APARTMENT', 'INDEPENDENT_HOUSE', 'VILLA', 'BUILDER_FLOOR', 'PLOT', 'SHOP', 'OFFICE', 'WAREHOUSE', 'SHOWROOM', 'AGRICULTURAL_LAND'] as const

export const handlers = [
  ...authHandlers,
  ...brokerProfileHandlers,
  ...listingHandlers,
  ...adminHandlers,
  ...moderationHandlers,
  ...shortlistHandlers,
  ...notificationHandlers,
  ...crmHandlers,
  ...enquiryHandlers,
  ...subscriptionHandlers,
  ...unbuiltHandlers(),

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
    const errors: FieldError[] = []
    const num = (k: string, opts: { int?: boolean; min?: number; max?: number } = {}) => {
      const raw = s.get(k)
      if (raw === null || raw === '') return undefined
      const n = Number(raw)
      if (!Number.isFinite(n) || (opts.int && !Number.isInteger(n))) errors.push({ field: k, code: 'TYPE_MISMATCH', message: `${k} must be a number` })
      else if ((opts.min !== undefined && n < opts.min) || (opts.max !== undefined && n > opts.max)) {
        errors.push({ field: k, code: 'RANGE', message: `${k} must be between ${opts.min ?? 0} and ${opts.max ?? '∞'}` })
      } else return n
      return undefined
    }
    const oneOf = (k: string, allowed: readonly string[]) => {
      const v = s.get(k)
      if (v && !allowed.includes(v)) errors.push({ field: k, code: 'TYPE_MISMATCH', message: `${k} has an unknown value` })
      return v || undefined
    }
    const listOf = (k: string, allowed?: readonly string[], max?: number) => {
      const values = list(s.get(k))
      if (allowed && values.some((v) => !allowed.includes(v))) errors.push({ field: k, code: 'TYPE_MISMATCH', message: `${k} has an unknown value` })
      if (max !== undefined && values.length > max) errors.push({ field: k, code: 'SIZE', message: `${k} allows at most ${max} values` })
      return values
    }

    const city = s.get('city')
    if (!city) errors.push({ field: 'city', code: 'REQUIRED', message: 'city is required' })
    const transactionType = oneOf('transactionType', ['SALE', 'RENT'])
    const furnishing = oneOf('furnishing', ['UNFURNISHED', 'SEMI_FURNISHED', 'FURNISHED'])
    const posterType = oneOf('posterType', ['OWNER', 'BROKER'])
    const sort = oneOf('sort', ['RELEVANCE', 'NEWEST', 'PRICE_ASC', 'PRICE_DESC']) ?? 'RELEVANCE'
    const types = listOf('propertyTypes', PROPERTY_TYPES)
    const locs = listOf('localities', undefined, 20)
    const bedsRaw = listOf('bedrooms', undefined, 21)
    const beds = bedsRaw.map(Number)
    if (beds.some((b) => !Number.isInteger(b) || b < 0 || b > 20)) errors.push({ field: 'bedrooms', code: 'RANGE', message: 'bedrooms must be 0–20' })
    const [minP, maxP] = [num('minPrice', { int: true, min: 0 }), num('maxPrice', { int: true, min: 0 })]
    const [minA, maxA] = [num('minAreaSqft', { min: 0 }), num('maxAreaSqft', { min: 0 })]
    const page = num('page', { int: true, min: 0 }) ?? 0
    const size = num('size', { int: true, min: 1, max: 50 }) ?? 20
    const q = s.get('q')?.trim().toLowerCase()
    if (q && q.length > 100) errors.push({ field: 'q', code: 'SIZE', message: 'q must be at most 100 characters' })
    if (!errors.length && page * size > 10_000) errors.push({ field: 'page', code: 'MAX_RESULT_WINDOW', message: 'page * size must be at most 10000' })
    if (errors.length) return validationFailed(errors)
    if ((minP !== undefined && maxP !== undefined && minP > maxP) || (minA !== undefined && maxA !== undefined && minA > maxA)) {
      return problem(400, 'INVALID_RANGE', 'Minimum is greater than maximum')
    }
    if (!cities.some((c) => c.slug === city) || !isCityActive(city!)) return problem(404, 'CITY_NOT_FOUND', 'City not found')

    let result = properties.filter(
      (p) =>
        p.status === 'ACTIVE' &&
        p.city?.slug === city &&
        isLocalityActive(city, p.locality!.slug!) &&
        (!transactionType || p.transactionType === transactionType) &&
        (!types.length || types.includes(p.propertyType!)) &&
        (!locs.length || locs.includes(p.locality!.slug!)) &&
        (!beds.length || beds.includes(p.bedrooms ?? -1)) &&
        (minP === undefined || p.price! >= minP) &&
        (maxP === undefined || p.price! <= maxP) &&
        (minA === undefined || p.area!.sqft! >= minA) &&
        (maxA === undefined || p.area!.sqft! <= maxA) &&
        (!furnishing || p.details?.furnishing === furnishing) &&
        (!posterType || p.posterType === posterType) &&
        // Backend: full-text on title + description (mock: every word must appear).
        (!q || q.split(/\s+/).every((w) => `${p.title} ${p.description ?? ''}`.toLowerCase().includes(w))),
    )
    // Ties (and RELEVANCE, which is NEWEST without q; the mock has no text score) → newest published first.
    const newest = (a: PropertyDetail, b: PropertyDetail) => b.publishedAt!.localeCompare(a.publishedAt!) || b.id!.localeCompare(a.id!)
    if (sort === 'PRICE_ASC') result = [...result].sort((a, b) => a.price! - b.price! || newest(a, b))
    else if (sort === 'PRICE_DESC') result = [...result].sort((a, b) => b.price! - a.price! || newest(a, b))
    else result = [...result].sort(newest)

    return HttpResponse.json({
      page,
      size,
      totalItems: result.length,
      totalPages: Math.ceil(result.length / size),
      items: result.slice(page * size, page * size + size).map((p) => withShortlist(request, toSummary(p))),
    })
  }),

  http.get(`${API}/properties/:publicId`, async ({ params, request }) => {
    await delay()
    const p = properties.find((x) => x.id === params.publicId)
    if (!p || !canView(request, p)) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
    return HttpResponse.json({ ...viewFor(request, p), isShortlisted: withShortlist(request, p).isShortlisted })
  }),
]
