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

const IST = 'Asia/Kolkata'
const timeFmt = new Intl.DateTimeFormat('en-IN', { hour: 'numeric', minute: '2-digit', hour12: true, timeZone: IST })
const weekdayFmt = new Intl.DateTimeFormat('en-IN', { weekday: 'short', timeZone: IST })
const dayMonthFmt = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', timeZone: IST })
const dayKeyFmt = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: IST })

/** "12 Nov" (Asia/Kolkata), for near dates such as a featured end. */
export const formatDayMonth = (iso: string): string => dayMonthFmt.format(new Date(iso))

/** "5:00 PM" (Asia/Kolkata). */
export const formatTime = (iso: string): string => timeFmt.format(new Date(iso)).replace(/\s?(am|pm)$/i, (m) => ` ${m.trim().toUpperCase()}`)

/** "2026-12-05": the calendar day in Asia/Kolkata (for grouping and comparisons). */
export const istDayKey = (d: Date | string): string => dayKeyFmt.format(typeof d === 'string' ? new Date(d) : d)

/** "Today, 5:00 PM" · "Tomorrow, 10:00 AM" · "Yesterday, 5:00 PM" · "Fri, 4:30 PM" (next 6 days) · "12 Dec, 4:30 PM". */
export function formatDayTime(iso: string, now: Date = new Date()): string {
  const date = new Date(iso)
  const dayMs = 86_400_000
  const key = istDayKey(date)
  const time = formatTime(iso)
  if (key === istDayKey(now)) return `Today, ${time}`
  if (key === istDayKey(new Date(now.getTime() + dayMs))) return `Tomorrow, ${time}`
  if (key === istDayKey(new Date(now.getTime() - dayMs))) return `Yesterday, ${time}`
  // Weekday names only for the coming days; past dates always show the date.
  const ahead = date.getTime() - now.getTime()
  if (ahead > 0 && ahead < 6 * dayMs) return `${weekdayFmt.format(date)}, ${time}`
  return `${dayMonthFmt.format(date)}, ${time}`
}

/** "just now" · "5 min ago" · "2 h ago" · "3 days ago" · else "12 Nov 2026". */
export function formatAgo(iso: string, now: Date = new Date()): string {
  const minutes = Math.floor((now.getTime() - new Date(iso).getTime()) / 60_000)
  if (minutes < 1) return 'just now'
  if (minutes < 60) return `${minutes} min ago`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours} h ago`
  const days = Math.floor(hours / 24)
  if (days === 1) return 'yesterday'
  if (days < 7) return `${days} days ago`
  return dateFmt.format(new Date(iso))
}

/** "+91 98765 43210" from E.164 (other shapes are returned as given). */
export function formatPhone(phone: string): string {
  const m = /^\+91(\d{5})(\d{5})$/.exec(phone)
  return m ? `+91 ${m[1]} ${m[2]}` : phone
}

/** The 10 national digits of an Indian number, for tel: / wa.me links. */
export const phoneDigits = (phone: string): string => phone.replace(/\D/g, '').slice(-10)
