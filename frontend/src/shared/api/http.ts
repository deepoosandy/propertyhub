import { env } from '@/shared/config/env'
import { tokenStore } from './token'
import type { Problem } from './types'

export class ApiError extends Error {
  readonly status: number
  readonly code: string | undefined
  readonly problem: Problem | undefined
  /** Seconds from the `Retry-After` header (429), when present. */
  readonly retryAfter: number | undefined

  constructor(status: number, problem?: Problem, retryAfter?: number) {
    super(problem?.title ?? `HTTP ${status}`)
    this.status = status
    this.code = problem?.code
    this.problem = problem
    this.retryAfter = retryAfter
  }

  /** A Problem extension member (e.g. `leadId`, `verificationStatus`) when it is a string. */
  member(name: string): string | undefined {
    const value = (this.problem as Record<string, unknown> | undefined)?.[name]
    return typeof value === 'string' ? value : undefined
  }
}

/** Network failure (offline, DNS, CORS) — distinct from an HTTP error response. */
export class NetworkError extends Error {}

type Query = Record<string, string | number | boolean | Array<string | number> | undefined>

function toSearch(query?: Query): string {
  if (!query) return ''
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === '') continue
    if (Array.isArray(value)) {
      if (value.length) params.set(key, value.join(','))
    } else {
      params.set(key, String(value))
    }
  }
  const s = params.toString()
  return s ? `?${s}` : ''
}

export interface HttpOptions {
  method?: string
  query?: Query
  body?: unknown
  signal?: AbortSignal
  /** Skip the bearer header and the 401 → refresh → retry cycle (used by /auth/* calls). */
  anonymous?: boolean
}

async function send(path: string, options: HttpOptions, token: string | null): Promise<Response> {
  const headers: Record<string, string> = {}
  const isForm = options.body instanceof FormData
  if (options.body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = `Bearer ${token}`
  try {
    return await fetch(`${env.apiBaseUrl}${path}${toSearch(options.query)}`, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : isForm ? (options.body as FormData) : JSON.stringify(options.body),
      credentials: 'include',
      signal: options.signal,
    })
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === 'AbortError') throw cause
    throw new NetworkError('Network request failed', { cause })
  }
}

export async function http<T>(path: string, options: HttpOptions = {}): Promise<T> {
  const token = options.anonymous ? null : tokenStore.get()
  let response = await send(path, options, token)

  // Access token expired → rotate once via the refresh cookie, then retry.
  if (response.status === 401 && token && !options.anonymous) {
    const fresh = await tokenStore.refresh()
    if (fresh) response = await send(path, options, fresh)
  }

  if (!response.ok) {
    let problem: Problem | undefined
    try {
      problem = (await response.json()) as Problem
    } catch {
      problem = undefined
    }
    const retryAfter = Number(response.headers.get('Retry-After'))
    throw new ApiError(response.status, problem, Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : undefined)
  }
  // 204, or 200 "Applied (empty body)" (e.g. moderation decisions).
  const text = response.status === 204 ? '' : await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}
