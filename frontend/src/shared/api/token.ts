/**
 * In-memory access token (ADR-006: never localStorage). The refresh token lives in an
 * HttpOnly cookie the browser sends to /api/v1/auth/* automatically.
 */
let accessToken: string | null = null
let refresher: (() => Promise<string | null>) | null = null
let inflight: Promise<string | null> | null = null

export const tokenStore = {
  get: () => accessToken,
  set: (token: string | null) => {
    accessToken = token
  },
  /** Registered by the auth feature; shared/ never imports features/. */
  setRefresher: (fn: (() => Promise<string | null>) | null) => {
    refresher = fn
  },
  /** Single-flight refresh: concurrent 401s share one /auth/refresh call. */
  refresh: (): Promise<string | null> => {
    if (!refresher) return Promise.resolve(null)
    inflight ??= refresher().finally(() => {
      inflight = null
    })
    return inflight
  },
}
