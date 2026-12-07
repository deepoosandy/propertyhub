import { ApiError } from '@/shared/api/http'

const LIMIT_CODES = ['LISTING_LIMIT_REACHED', 'LEAD_LIMIT_REACHED'] as const
type LimitCode = (typeof LIMIT_CODES)[number]

/** True for the plan-limit Problems (409 LISTING_LIMIT_REACHED / LEAD_LIMIT_REACHED). */
export function isPlanLimitError(error: unknown): error is ApiError & { code: LimitCode } {
  return error instanceof ApiError && (LIMIT_CODES as readonly (string | undefined)[]).includes(error.code)
}

export function limitOf(error: ApiError): number | undefined {
  const value = (error.problem as Record<string, unknown> | undefined)?.limit
  return typeof value === 'number' ? value : undefined
}

