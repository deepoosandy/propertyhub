// Mock admin location endpoints. Active flags live here so public /cities lookups reflect toggles.
import { delay, http, HttpResponse } from 'msw'
import type { ActiveToggle, AdminCity, AdminLocality } from '@/shared/api/types'
import { currentUser } from './auth'
import { cities, localities } from './data'

const API = '/api/v1'
const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

/** Inactive slugs: city slugs and `city/locality` keys. Everything else is active. */
let inactive = new Set<string>()
export function resetMockAdmin() {
  inactive = new Set()
}
export const isCityActive = (city: string) => !inactive.has(city)
export const isLocalityActive = (city: string, locality: string) => !inactive.has(`${city}/${locality}`)

function toAdminLocality(city: string, slug: string): AdminLocality | undefined {
  const l = localities[city]?.find((x) => x.slug === slug)
  return l && { id: l.id!, name: l.name!, slug: l.slug!, pincode: l.pincode ?? null, active: isLocalityActive(city, slug) }
}

function toAdminCity(slug: string): AdminCity | undefined {
  const c = cities.find((x) => x.slug === slug)
  if (!c) return undefined
  const locs = localities[slug] ?? []
  return {
    id: c.id!,
    name: c.name!,
    slug,
    state: c.state ?? '',
    active: isCityActive(slug),
    localityCount: locs.length,
    activeLocalityCount: locs.filter((l) => isLocalityActive(slug, l.slug!)).length,
  }
}

function guard(request: Request) {
  const user = currentUser(request)
  if (!user) return problem(401, 'UNAUTHENTICATED', 'Login required')
  if (!user.roles?.includes('ADMIN')) return problem(403, 'FORBIDDEN', 'Admin only')
  return null
}

export const adminHandlers = [
  http.get(`${API}/admin/cities`, async ({ request }) => {
    await delay()
    return guard(request) ?? HttpResponse.json(cities.map((c) => toAdminCity(c.slug!)!))
  }),

  http.patch(`${API}/admin/cities/:citySlug`, async ({ params, request }) => {
    await delay()
    const denied = guard(request)
    if (denied) return denied
    const slug = params.citySlug as string
    if (!toAdminCity(slug)) return problem(404, 'CITY_NOT_FOUND', 'City not found')
    const { active } = (await request.json()) as ActiveToggle
    if (typeof active !== 'boolean') return problem(400, 'VALIDATION_FAILED', 'active is required')
    if (active) inactive.delete(slug)
    else inactive.add(slug)
    return HttpResponse.json(toAdminCity(slug))
  }),

  http.get(`${API}/admin/cities/:citySlug/localities`, async ({ params, request }) => {
    await delay()
    const denied = guard(request)
    if (denied) return denied
    const slug = params.citySlug as string
    const locs = localities[slug]
    if (!locs) return problem(404, 'CITY_NOT_FOUND', 'City not found')
    const sorted = [...locs].sort((a, b) => a.name!.localeCompare(b.name!))
    return HttpResponse.json(sorted.map((l) => toAdminLocality(slug, l.slug!)!))
  }),

  http.patch(`${API}/admin/cities/:citySlug/localities/:localitySlug`, async ({ params, request }) => {
    await delay()
    const denied = guard(request)
    if (denied) return denied
    const city = params.citySlug as string
    const slug = params.localitySlug as string
    if (!toAdminLocality(city, slug)) return problem(404, 'LOCALITY_NOT_FOUND', 'Locality not found')
    const { active } = (await request.json()) as ActiveToggle
    if (typeof active !== 'boolean') return problem(400, 'VALIDATION_FAILED', 'active is required')
    const key = `${city}/${slug}`
    if (active) inactive.delete(key)
    else inactive.add(key)
    return HttpResponse.json(toAdminLocality(city, slug))
  }),
]
