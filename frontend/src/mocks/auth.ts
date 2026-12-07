// Mock identity store for dev/tests. Emulates the HttpOnly refresh cookie with sessionStorage.
import { http, HttpResponse, delay } from 'msw'
import type { UserProfile } from '@/shared/api/types'

const API = '/api/v1'
const KEY = 'ph.mock.session'
export const MOCK_OTP = '123456'
/** Logging in with this number yields an ADMIN user (dev/tests only). */
export const MOCK_ADMIN_PHONE = '+919999900000'
/** Logging in with this number yields a MODERATOR (no broker verification). */
export const MOCK_MODERATOR_PHONE = '+919999900001'
/** Logging in with this number yields a VERIFIED BROKER (CRM, dev/tests only). */
export const MOCK_BROKER_PHONE = '+919999900002'

interface Db {
  users: Record<string, UserProfile> // by phone
  challenges: Record<string, string> // challengeId → phone
  // Like real JWTs, every access token issued in the session stays valid until logout (a refresh
  // does not revoke earlier ones), so racing refresh/login responses cannot sign the app out (T-016).
  session: { tokens: string[]; phone: string } | null
}

const storage = typeof sessionStorage === 'undefined' ? null : sessionStorage
let db: Db = load()

function load(): Db {
  try {
    const raw = storage?.getItem(KEY)
    if (raw) return JSON.parse(raw) as Db
  } catch {
    /* ignore */
  }
  return { users: {}, challenges: {}, session: null }
}
function save() {
  storage?.setItem(KEY, JSON.stringify(db))
}
export function resetMockAuth() {
  db = { users: {}, challenges: {}, session: null }
  storage?.removeItem(KEY)
}

const problem = (status: number, code: string, title: string) =>
  HttpResponse.json({ type: 'about:blank', title, status, code }, { status })

/** Returns the signed-in user when the request carries an access token issued in this session. */
export function currentUser(request: Request): UserProfile | null {
  const auth = request.headers.get('Authorization')
  if (!db.session?.tokens?.some((t) => auth === `Bearer ${t}`)) return null
  return db.users[db.session.phone] ?? null
}

/** Replaces a stored user (by phone), e.g. after PUT /me/broker-profile. */
export function saveMockUser(user: UserProfile) {
  db.users[user.phone!] = user
  save()
}

/** Tests: pre-seed a user before they log in (e.g. a REJECTED broker applicant). */
export const seedMockUser = saveMockUser

/** Users who signed in during this mock session (for GET /admin/users). */
export const mockSessionUsers = (): UserProfile[] => Object.values(db.users)

function issue(phone: string) {
  const token = `mock-access-${Date.now()}-${Math.random().toString(36).slice(2)}`
  const tokens = db.session?.phone === phone ? (db.session.tokens ?? []) : []
  db.session = { tokens: [...tokens, token], phone }
  save()
  return { accessToken: token, accessTokenExpiresIn: 900, user: db.users[phone] }
}

export const authHandlers = [
  http.post(`${API}/auth/otp/request`, async ({ request }) => {
    await delay()
    const { phone } = (await request.json()) as { phone: string }
    if (!/^\+91[6-9]\d{9}$/.test(phone)) return problem(400, 'VALIDATION_FAILED', 'Invalid phone')
    const challengeId = `mock-challenge-${Object.keys(db.challenges).length + 1}`
    db.challenges[challengeId] = phone
    save()
    return HttpResponse.json({ challengeId, expiresInSeconds: 300, resendAfterSeconds: 30 }, { status: 202 })
  }),

  http.post(`${API}/auth/otp/verify`, async ({ request }) => {
    await delay()
    const { challengeId, code } = (await request.json()) as { challengeId: string; code: string }
    const phone = db.challenges[challengeId]
    if (!phone || code !== MOCK_OTP) return problem(400, 'OTP_INVALID', 'Invalid OTP')
    const roles: UserProfile['roles'] =
      phone === MOCK_ADMIN_PHONE ? ['USER', 'ADMIN'] : phone === MOCK_MODERATOR_PHONE ? ['USER', 'MODERATOR'] : ['USER']
    db.users[phone] ??=
      phone === MOCK_BROKER_PHONE
        ? {
            id: `mock-user-${phone.slice(-4)}`,
            phone,
            fullName: 'Amit Broker',
            roles: ['USER', 'BROKER'],
            brokerProfile: {
              agencyName: 'Awadh Properties',
              operatingCities: ['lucknow', 'balrampur'],
              verificationStatus: 'VERIFIED',
            },
          }
        : { id: `mock-user-${phone.slice(-4)}`, phone, roles }
    return HttpResponse.json(issue(phone))
  }),

  http.post(`${API}/auth/refresh`, async () => {
    await delay(150)
    if (!db.session) return problem(401, 'UNAUTHORIZED', 'No session')
    return HttpResponse.json(issue(db.session.phone))
  }),

  http.post(`${API}/auth/logout`, () => {
    db.session = null
    save()
    return new HttpResponse(null, { status: 204 })
  }),

  http.get(`${API}/me`, ({ request }) => {
    const user = currentUser(request)
    return user ? HttpResponse.json(user) : problem(401, 'UNAUTHORIZED', 'Login required')
  }),

  http.patch(`${API}/me`, async ({ request }) => {
    const user = currentUser(request)
    if (!user) return problem(401, 'UNAUTHORIZED', 'Login required')
    const patch = (await request.json()) as Partial<UserProfile>
    const updated = { ...user, ...patch }
    db.users[user.phone!] = updated
    save()
    return HttpResponse.json(updated)
  }),
]
