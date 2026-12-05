import type { Lead } from '@/shared/api/types'
import { formatHeadline, formatPrice } from '@/shared/lib/format'

/** "3 BHK Flat · Gomti Nagar +1 · ₹60 L–₹1 Cr" or the first interested property. Missing parts dropped. */
export function requirementSummary(lead: Pick<Lead, 'requirement' | 'interestedProperties'>): string {
  const r = lead.requirement
  if (r && (r.bedrooms?.length || r.propertyTypes?.length || r.localities?.length || r.budgetMin || r.budgetMax)) {
    const parts: string[] = []
    const bhk = r.bedrooms?.length ? `${[...r.bedrooms].sort((a, b) => a - b).join('/')} BHK` : ''
    const types = r.propertyTypes?.length ? formatHeadline({ propertyType: r.propertyTypes[0] }) + (r.propertyTypes.length > 1 ? ` +${r.propertyTypes.length - 1}` : '') : ''
    if (bhk || types) parts.push([bhk, types].filter(Boolean).join(' '))
    if (r.localities?.length) parts.push(r.localities[0] + (r.localities.length > 1 ? ` +${r.localities.length - 1}` : ''))
    const tx = r.transactionType ?? 'SALE'
    if (r.budgetMin && r.budgetMax) parts.push(`${formatPrice(r.budgetMin, tx)}–${formatPrice(r.budgetMax, tx)}`)
    else if (r.budgetMax) parts.push(`up to ${formatPrice(r.budgetMax, tx)}`)
    else if (r.budgetMin) parts.push(`from ${formatPrice(r.budgetMin, tx)}`)
    return parts.join(' · ')
  }
  const p = lead.interestedProperties?.[0]
  if (!p) return ''
  return [formatHeadline(p), p.locality?.name, p.price !== undefined ? formatPrice(p.price, p.transactionType) : ''].filter(Boolean).join(' · ')
}
