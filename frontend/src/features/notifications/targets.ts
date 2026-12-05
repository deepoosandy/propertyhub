import type { NotificationTarget } from '@/shared/api/types'

/**
 * Deep link per target. LEAD → the lead, but only for a VERIFIED broker (`crm`); owners and
 * unverified brokers get the received-enquiries inbox (the backend targets the poster's lead for
 * every poster). FOLLOW_UP / SITE_VISIT carry their own id, not the lead's (no lookup endpoint),
 * so they open the CRM "Today" page / the visits week. ENQUIRY → Enquiries sent.
 */
export function targetPath(target: NotificationTarget | undefined, crm: boolean): string | undefined {
  switch (target?.type) {
    case 'LEAD':
      return crm ? `/crm/leads/${encodeURIComponent(target.publicId)}` : '/me/enquiries/received'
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
