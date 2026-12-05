import type { NotificationTarget } from '@/shared/api/types'

/**
 * Deep link per target. LEAD → the lead. FOLLOW_UP / SITE_VISIT carry their own id, not the lead's
 * (no lookup endpoint), so they open the CRM "Today" page / the visits week. ENQUIRY → Enquiries sent.
 */
export function targetPath(target: NotificationTarget | undefined): string | undefined {
  switch (target?.type) {
    case 'LEAD':
      return `/crm/leads/${encodeURIComponent(target.publicId)}`
    case 'FOLLOW_UP':
      return '/crm'
    case 'SITE_VISIT':
      return '/crm/visits'
    case 'ENQUIRY':
      return '/me/enquiries/sent'
    default:
      return undefined
  }
}
