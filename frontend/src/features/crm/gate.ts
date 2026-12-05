import { ApiError } from '@/shared/api/http'

export type GateStatus = 'UNVERIFIED' | 'PENDING' | 'REJECTED' | 'NOT_BROKER' | 'NOT_AVAILABLE'

/**
 * 403 from any /crm endpoint → which gate to show; undefined for other errors. CRM_ACCESS_DENIED is
 * "not a broker" for users without the BROKER role, otherwise neutral (e.g. not entitled).
 */
export function gateStatus(error: unknown, isBroker: boolean): GateStatus | undefined {
  if (!(error instanceof ApiError) || error.status !== 403) return undefined
  if (error.code === 'CRM_BROKER_NOT_VERIFIED') {
    const s = error.member('verificationStatus')
    return s === 'PENDING' || s === 'REJECTED' ? s : 'UNVERIFIED'
  }
  return isBroker ? 'NOT_AVAILABLE' : 'NOT_BROKER'
}
