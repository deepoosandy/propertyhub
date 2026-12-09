import type { UserProfile } from '@/shared/api/types'

/** Display gating only (the server enforces audience with 403 PLAN_NOT_AVAILABLE): broker plans are for VERIFIED brokers, owner plans for everyone else. */
export const isVerifiedBroker = (user: UserProfile | null | undefined): boolean =>
  !!user?.roles?.includes('BROKER') && user.brokerProfile?.verificationStatus === 'VERIFIED'
