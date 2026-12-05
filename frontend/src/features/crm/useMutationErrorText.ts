import { errorMessage } from '@/shared/lib/errors'
import { isConcurrent } from './api'
import { CRM_ERRORS, CRM_FIELD_LABELS } from './labels'

/** Inline error text for CRM sheets; CONCURRENT_UPDATE is already a toast (api.ts), so none inline. */
export function crmErrorText(error: unknown): string | undefined {
  if (!error || isConcurrent(error)) return undefined
  return errorMessage(error, CRM_ERRORS, CRM_FIELD_LABELS)
}

export function useMutationErrorText() {
  return crmErrorText
}
