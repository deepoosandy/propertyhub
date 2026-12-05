// Mock enquiries (REQ-003): POST /properties/{publicId}/enquiries, GET /me/enquiries/received|sent.
// Mirrors the backend errors: OTP_REQUIRED / OTP_INVALID (signed out), LISTING_NOT_FOUND (not ACTIVE),
// OWN_LISTING_ENQUIRY, 429 ENQUIRY_TOO_SOON (same phone + listing within 24 h, Retry-After). The poster's
// lead is upserted in the CRM mock. Contract-shaped only; in-memory, seeded on first access.
import { delay, http, HttpResponse } from 'msw'
import type { Enquiry } from '@/shared/api/types'
import { currentUser, MOCK_BROKER_PHONE, MOCK_OTP } from './auth'
import { mockLeadForEnquiry } from './crm'
import { MOCK_OWNER_PHONE, properties, toSummary } from './data'
import { ownerOf } from './listings'

const API = '/api/v1'
const HOUR = 3_600_000
const DAY = 24 * HOUR
const problem = (status: number, code: string, title: string, headers?: Record<string, string>) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status, headers })

interface Row {
  enquiry: Enquiry
  buyerPhone: string
  posterPhone?: string
}
let rows: Row[] | null = null
let seq = 0
const nextId = () => `01JMOCKENQ${String(++seq).padStart(16, '0')}`

export function resetMockEnquiries() {
  rows = null
  seq = 0
}

function store(): Row[] {
  if (rows) return rows
  const now = Date.now()
  const active = properties.filter((p) => p.status === 'ACTIVE')
  const ownerExpired = properties.find((p) => ownerOf(p.id!) === MOCK_OWNER_PHONE && p.status === 'EXPIRED')
  const row = (posterPhone: string | undefined, buyerName: string, buyerPhone: string, p: (typeof properties)[number] | undefined, message: string | undefined, ageMs: number, channel = 'FORM'): Row => ({
    posterPhone,
    buyerPhone,
    enquiry: { id: nextId(), property: p ? toSummary(p) : undefined, buyerName, message, channel, createdAt: new Date(now - ageMs).toISOString() },
  })
  rows = [
    row(MOCK_OWNER_PHONE, 'Rahul Srivastava', '+919811100011', ownerExpired, 'Is the price negotiable? Can I visit on Sunday?', 2 * HOUR),
    row(MOCK_OWNER_PHONE, 'Priya Mishra', '+919811100012', ownerExpired, undefined, 3 * DAY, 'CALL_CLICK'),
    row(MOCK_BROKER_PHONE, 'Rahul Srivastava', '+919876543210', active[0], 'Is the price negotiable?', 2 * DAY),
    row(undefined, 'Asha Verma', MOCK_OWNER_PHONE, active[2], "I'm interested in this property. Please share details.", 3 * DAY),
  ]
  return rows
}

const page = (items: Enquiry[], url: URL) => {
  const p = Number(url.searchParams.get('page') ?? 0)
  const size = Math.min(Number(url.searchParams.get('size') ?? 20), 50)
  return { page: p, size, totalItems: items.length, totalPages: Math.ceil(items.length / size), items: items.slice(p * size, p * size + size) }
}
const newest = (a: Row, b: Row) => (b.enquiry.createdAt ?? '').localeCompare(a.enquiry.createdAt ?? '')

export const enquiryHandlers = [
  http.post(`${API}/properties/:publicId/enquiries`, async ({ params, request }) => {
    await delay()
    const body = (await request.json()) as { name?: string; phone?: string; otpChallengeId?: string; otpCode?: string; message?: string; channel?: string }
    const user = currentUser(request)
    let phone = user?.phone
    if (!user) {
      if (!body.phone || !body.otpChallengeId || !body.otpCode) return problem(400, 'OTP_REQUIRED', 'Verify your phone with an OTP')
      if (!/^\+91[6-9]\d{9}$/.test(body.phone)) return problem(400, 'INVALID_PHONE', 'Phone number is not valid')
      if (body.otpCode !== MOCK_OTP) return problem(400, 'OTP_INVALID', 'Invalid OTP')
      phone = body.phone
    }
    const p = properties.find((x) => x.id === params.publicId && x.status === 'ACTIVE')
    if (!p) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
    const posterPhone = ownerOf(p.id!)
    if (posterPhone === phone) return problem(400, 'OWN_LISTING_ENQUIRY', 'You cannot enquire about your own listing')
    const recent = store().find((r) => r.buyerPhone === phone && r.enquiry.property?.id === p.id && Date.parse(r.enquiry.createdAt!) > Date.now() - DAY)
    if (recent) {
      const left = Math.ceil((Date.parse(recent.enquiry.createdAt!) + DAY - Date.now()) / 1000)
      return problem(429, 'ENQUIRY_TOO_SOON', 'You already enquired about this listing today', { 'Retry-After': String(left) })
    }
    const name = body.name?.trim() || user?.fullName
    const enquiry: Enquiry = { id: nextId(), property: toSummary(p), buyerName: name, message: body.message, channel: body.channel ?? 'FORM', createdAt: new Date().toISOString() }
    store().unshift({ enquiry, buyerPhone: phone!, posterPhone })
    if (posterPhone) mockLeadForEnquiry(posterPhone, { name, phone: phone!, message: body.message, enquiryId: enquiry.id }, enquiry.property)
    return HttpResponse.json(enquiry, { status: 201 })
  }),

  http.get(`${API}/me/enquiries/received`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const items = store()
      .filter((r) => r.posterPhone === user.phone)
      .sort(newest)
      .map((r) => ({ ...r.enquiry, buyerPhone: r.buyerPhone, leadId: mockLeadForEnquiry(user.phone!, { name: r.enquiry.buyerName, phone: r.buyerPhone }, r.enquiry.property, false) }))
    return HttpResponse.json(page(items, new URL(request.url)))
  }),

  http.get(`${API}/me/enquiries/sent`, async ({ request }) => {
    await delay()
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const items = store().filter((r) => r.buyerPhone === user.phone).sort(newest).map((r) => r.enquiry)
    return HttpResponse.json(page(items, new URL(request.url)))
  }),
]
