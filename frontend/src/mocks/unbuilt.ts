// Endpoints the backend has not built yet (enquiries, contact reveal). Served by MSW in both
// full-mock mode and the real-backend dev mode (VITE_MOCK_UNBUILT); everything else passes through.
import { delay, http, HttpResponse } from 'msw'
import type { PropertySummary } from '@/shared/api/types'
import { currentUser, MOCK_OTP } from './auth'
import { properties, toSummary } from './data'

const API = '/api/v1'
const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

interface Options {
  /** Real-backend mode: the access token is a real JWT the mock can't verify, so any bearer counts as logged in. */
  trustAnyBearer?: boolean
}

export function unbuiltHandlers({ trustAnyBearer = false }: Options = {}) {
  const signedIn = (request: Request) =>
    !!currentUser(request) || (trustAnyBearer && !!request.headers.get('Authorization')?.startsWith('Bearer '))
  // In real-backend mode listings live in the backend, so unknown ids get a minimal stand-in.
  const listing = (id: string): PropertySummary | undefined => {
    const p = properties.find((x) => x.id === id)
    return p ? toSummary(p) : trustAnyBearer ? { id } : undefined
  }

  return [
    http.post(`${API}/properties/:publicId/contact`, async ({ params, request }) => {
      await delay()
      if (!signedIn(request)) return problem(401, 'UNAUTHORIZED', 'Login required')
      const p = properties.find((x) => x.id === params.publicId)
      if (!p && !trustAnyBearer) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
      return HttpResponse.json({ name: p?.poster?.name ?? 'Poster (mock)', phone: '+919876500000', whatsappAvailable: true })
    }),

    http.post(`${API}/properties/:publicId/enquiries`, async ({ params, request }) => {
      await delay()
      const body = (await request.json()) as { otpCode?: string; name?: string; message?: string }
      if (!signedIn(request) && body.otpCode !== MOCK_OTP) return problem(400, 'OTP_INVALID', 'Invalid OTP')
      const property = listing(params.publicId as string)
      if (!property) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
      return HttpResponse.json(
        { id: 'mock-enquiry', property, buyerName: body.name, message: body.message, channel: 'FORM', createdAt: new Date().toISOString() },
        { status: 201 },
      )
    }),
  ]
}
