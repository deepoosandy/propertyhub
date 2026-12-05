// Mock shortlist (GET/PUT/DELETE /me/shortlist*). In-memory per phone, newest saved first.
import { delay, http, HttpResponse } from 'msw'
import type { PropertySummary } from '@/shared/api/types'
import { currentUser } from './auth'
import { properties, toSummary } from './data'

const API = '/api/v1'
const MAX = 500 // contract default (SHORTLIST_FULL)
const KEY = 'ph.mock.shortlist'
const storage = typeof sessionStorage === 'undefined' ? null : sessionStorage
// phone → listing ids, newest first. Kept in sessionStorage so a page reload in dev keeps it.
let saved = load()
function load(): Map<string, string[]> {
  try {
    return new Map(Object.entries(JSON.parse(storage?.getItem(KEY) ?? '{}') as Record<string, string[]>))
  } catch {
    return new Map()
  }
}
function save(phone: string, ids: string[]) {
  saved.set(phone, ids)
  storage?.setItem(KEY, JSON.stringify(Object.fromEntries(saved)))
}

export function resetMockShortlist() {
  saved = new Map()
  storage?.removeItem(KEY)
}

const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

/** Adds `isShortlisted` for authenticated callers (contract: absent for anonymous). */
export function withShortlist(request: Request, s: PropertySummary): PropertySummary {
  const user = currentUser(request)
  return user ? { ...s, isShortlisted: (saved.get(user.phone!) ?? []).includes(s.id!) } : s
}

export const shortlistHandlers = [
  http.get(`${API}/me/shortlist`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const sp = new URL(request.url).searchParams
    const page = Number(sp.get('page') ?? 0)
    const size = Math.min(Number(sp.get('size') ?? 20), 50)
    const items = (saved.get(user.phone!) ?? [])
      .map((id) => properties.find((p) => p.id === id))
      .filter((p) => p !== undefined)
      .map((p) => ({ ...toSummary(p), isShortlisted: true }))
    return HttpResponse.json({
      page,
      size,
      totalItems: items.length,
      totalPages: Math.ceil(items.length / size),
      items: items.slice(page * size, page * size + size),
    })
  }),

  http.put(`${API}/me/shortlist/:id`, async ({ request, params }) => {
    await delay(100)
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const id = params.id as string
    const p = properties.find((x) => x.id === id)
    if (!p || p.status !== 'ACTIVE') return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
    const list = saved.get(user.phone!) ?? []
    if (!list.includes(id)) {
      if (list.length >= MAX) return problem(409, 'SHORTLIST_FULL', 'Shortlist is full')
      save(user.phone!, [id, ...list])
    }
    return new HttpResponse(null, { status: 204 })
  }),

  http.delete(`${API}/me/shortlist/:id`, async ({ request, params }) => {
    await delay(100)
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    save(user.phone!, (saved.get(user.phone!) ?? []).filter((x) => x !== params.id))
    return new HttpResponse(null, { status: 204 })
  }),
]
