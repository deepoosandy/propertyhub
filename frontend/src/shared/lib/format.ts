import type { Area, PropertySummary } from '@/shared/api/types'

const LAKH = 100_000
const CRORE = 10_000_000
const inr = new Intl.NumberFormat('en-IN')

function trim(n: number): string {
  return Number.isInteger(n) ? String(n) : n.toFixed(2).replace(/\.?0+$/, '')
}

/** ₹85,000 · ₹45 L · ₹1.25 Cr · ₹18,000/month (rent is always grouped rupees). */
export function formatPrice(price: number, transactionType: 'SALE' | 'RENT' = 'SALE'): string {
  if (transactionType === 'RENT') return `₹${inr.format(price)}/month`
  if (price >= CRORE) return `₹${trim(Math.round((price / CRORE) * 100) / 100)} Cr`
  if (price >= LAKH) return `₹${trim(Math.round((price / LAKH) * 100) / 100)} L`
  return `₹${inr.format(price)}`
}

const UNIT_LABEL: Record<Area['unit'], string> = {
  SQFT: 'sq ft',
  SQYD: 'sq yd',
  SQM: 'sq m',
  ACRE: 'Acre',
  BIGHA: 'Bigha',
  BISWA: 'Biswa',
}

/** "1,150 sq ft" or "2 Bigha · ≈ 54,450 sq ft" (sqft comes from the API, never converted here). */
export function formatArea(area: Area): string {
  const main = `${inr.format(area.value)} ${UNIT_LABEL[area.unit]}`
  if (area.unit === 'SQFT' || area.sqft === undefined) return main
  return `${main} · ≈ ${inr.format(Math.round(area.sqft))} sq ft`
}

export const PROPERTY_TYPE_LABEL: Record<NonNullable<PropertySummary['propertyType']>, string> = {
  APARTMENT: 'Apartment',
  INDEPENDENT_HOUSE: 'Independent House',
  VILLA: 'Villa',
  BUILDER_FLOOR: 'Builder Floor',
  PLOT: 'Plot',
  SHOP: 'Shop',
  OFFICE: 'Office',
  WAREHOUSE: 'Warehouse',
  SHOWROOM: 'Showroom',
  AGRICULTURAL_LAND: 'Agricultural Land',
}

/** "2 BHK Apartment" — BHK only when bedrooms are known. */
export function formatHeadline(p: Pick<PropertySummary, 'bedrooms' | 'propertyType'>): string {
  const type = p.propertyType ? PROPERTY_TYPE_LABEL[p.propertyType] : 'Property'
  return p.bedrooms ? `${p.bedrooms} BHK ${type}` : type
}

const dateFmt = new Intl.DateTimeFormat('en-IN', {
  day: 'numeric',
  month: 'short',
  year: 'numeric',
  timeZone: 'Asia/Kolkata',
})

/** "12 Nov 2026" (Asia/Kolkata). */
export const formatDate = (iso: string): string => dateFmt.format(new Date(iso))

/** "Posted today" / "Posted 3 days ago" under 7 days, else "Posted 12 Nov 2026". */
export function formatPosted(iso: string, now: Date = new Date()): string {
  const date = new Date(iso)
  const days = Math.floor((now.getTime() - date.getTime()) / 86_400_000)
  if (days <= 0) return 'Posted today'
  if (days === 1) return 'Posted yesterday'
  if (days < 7) return `Posted ${days} days ago`
  return `Posted ${dateFmt.format(date)}`
}

/** Canonical details path: /{city}/{locality}/property/{slug}-{publicId} */
export function propertyPath(p: Pick<PropertySummary, 'id' | 'slug' | 'city' | 'locality'>): string {
  const city = p.city?.slug ?? 'city'
  const locality = p.locality?.slug ?? 'all'
  return `/${city}/${locality}/property/${p.slug}-${p.id}`
}
