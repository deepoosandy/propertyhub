import { ApiError } from '@/shared/api/http'
import { errorMessage } from '@/shared/lib/errors'
import { useToast } from '@/shared/ui'
import { CRM_ERRORS, CRM_FIELD_LABELS } from './labels'

/** Shows CONCURRENT_UPDATE (after the automatic retry) as a toast, everything else inline. */
export function useMutationErrorText() {
  const toast = useToast()
  return (error: unknown): string | undefined => {
    if (!error) return undefined
    if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
      toast.show(CRM_ERRORS.CONCURRENT_UPDATE!, 'error')
      return undefined
    }
    return errorMessage(error, CRM_ERRORS, CRM_FIELD_LABELS)
  }
}
