import { ApiError } from '@/shared/api/http'

export type GateStatus = 'UNVERIFIED' | 'PENDING' | 'REJECTED' | 'NOT_BROKER'

/** 403 from any /crm endpoint → which gate to show; undefined for other errors. */
export function gateStatus(error: unknown): GateStatus | undefined {
  if (!(error instanceof ApiError) || error.status !== 403) return undefined
  if (error.code === 'CRM_BROKER_NOT_VERIFIED') {
    const s = error.member('verificationStatus')
    return s === 'PENDING' || s === 'REJECTED' ? s : 'UNVERIFIED'
  }
  return 'NOT_BROKER'
}
