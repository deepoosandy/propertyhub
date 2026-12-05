// Endpoints the backend has not built yet (contact reveal). Served by MSW in both
// full-mock mode and the real-backend dev mode (VITE_MOCK_UNBUILT); everything else passes through.
import { delay, http, HttpResponse } from 'msw'
import { currentUser } from './auth'
import { properties } from './data'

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

  return [
    http.post(`${API}/properties/:publicId/contact`, async ({ params, request }) => {
      await delay()
      if (!signedIn(request)) return problem(401, 'UNAUTHORIZED', 'Login required')
      const p = properties.find((x) => x.id === params.publicId)
      if (!p && !trustAnyBearer) return problem(404, 'LISTING_NOT_FOUND', 'Listing not found')
      return HttpResponse.json({ name: p?.poster?.name ?? 'Poster (mock)', phone: '+919876500000', whatsappAvailable: true })
    }),
  ]
}
