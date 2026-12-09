// Display-only price formatting for plans (REQ-005). Prices come from the API in paise and are final (no tax added).
import type { Plan } from '@/shared/api/types'

const rupeeFmt = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 })

/** 99900 → "₹999", 249900 → "₹2,499" (whole rupees, Indian grouping). */
export const formatRupees = (paise: number): string => `₹${rupeeFmt.format(Math.round(paise / 100))}`

/** Price for `months` of a monthly plan after `discountPct`, rounded to the rupee, in paise. */
export const termPricePaise = (monthlyPaise: number, months: number, discountPct: number): number =>
  Math.round((monthlyPaise * months * (100 - discountPct)) / 100 / 100) * 100

export interface TermPrice {
  label: 'quarter' | 'year'
  paise: number
  discountPct: number
}

/** Quarterly and yearly prices of a paid plan with a discount; empty for free plans and add-ons. */
export function termPrices(plan: Plan): TermPrice[] {
  if (plan.kind !== 'PLAN' || plan.pricePaise === 0) return []
  const terms: TermPrice[] = []
  if (plan.quarterlyDiscountPct > 0)
    terms.push({ label: 'quarter', paise: termPricePaise(plan.pricePaise, 3, plan.quarterlyDiscountPct), discountPct: plan.quarterlyDiscountPct })
  if (plan.yearlyDiscountPct > 0)
    terms.push({ label: 'year', paise: termPricePaise(plan.pricePaise, 12, plan.yearlyDiscountPct), discountPct: plan.yearlyDiscountPct })
  return terms
}

/** Marketing copy for known add-ons (copy only; price, duration and limits still come from the API). */
const ADD_ON_BLURB: Record<string, string> = {
  OWNER_FEATURED: "Your listing at the top of its city's search",
}

/** Feature lines for a plan card, straight from the plan's data (absent limit = unlimited). */
export function planFeatures(plan: Plan): string[] {
  const out: string[] = []
  const count = (n: number | undefined, one: string, many: string) => (n === undefined ? `Unlimited ${many}` : `${n} ${n === 1 ? one : many}`)
  if (plan.kind === 'ADD_ON') {
    if (plan.maxActiveListings !== undefined) out.push(`+${plan.maxActiveListings} active ${plan.maxActiveListings === 1 ? 'listing' : 'listings'}`)
    if (ADD_ON_BLURB[plan.code]) out.push(ADD_ON_BLURB[plan.code]!)
    out.push(`Lasts ${plan.durationDays} days`)
    return out
  }
  out.push(count(plan.maxActiveListings, 'active listing', 'active listings'))
  if (plan.audience === 'OWNER') out.push(`Live for ${plan.durationDays} days`)
  if (plan.audience === 'BROKER') out.push(plan.maxOperatingCities === undefined ? 'All cities' : count(plan.maxOperatingCities, 'city', 'cities'))
  if (plan.crmEnabled) out.push(`CRM with ${count(plan.maxOpenLeads, 'open lead', 'open leads').replace(/^Unlimited/, 'unlimited')}`)
  if (plan.crmEnabled) out.push(plan.smsReminders ? 'Reminders in-app and by SMS' : 'Reminders in-app')
  if (plan.dailySummarySms) out.push('08:00 daily summary by SMS')
  if (plan.featuredPerMonth > 0) out.push(`${plan.featuredPerMonth} featured ${plan.featuredPerMonth === 1 ? 'listing' : 'listings'} a month`)
  if (plan.audience === 'BROKER') out.push('Verified badge')
  if (plan.priorityReview) out.push('Priority in the review queue')
  return out
}
