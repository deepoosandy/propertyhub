import { ApiError, NetworkError } from '@/shared/api/http'

// Global copy: docs/design/design-system.md §5. Feature codes override via `byCode`.
export function errorMessage(error: unknown, byCode: Record<string, string> = {}): string {
  if (error instanceof NetworkError) {
    return "You're offline or the network is slow. Check your connection and retry."
  }
  if (error instanceof ApiError) {
    if (error.code && byCode[error.code]) return byCode[error.code]!
    if (error.status === 401) return 'Please log in to continue.'
    if (error.status === 403) return "You don't have access to this."
    if (error.status === 404) return 'This page or listing no longer exists.'
    if (error.status === 429) return 'Too many attempts. Please wait a minute and try again.'
  }
  return 'Something went wrong on our side. Please try again.'
}
