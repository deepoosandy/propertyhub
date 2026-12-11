// Dev/test fixtures only. Real cities and localities come from the database via GET /cities.
import type { City, Locality, PropertyDetail, PropertyStatus, PropertySummary, PropertyType } from '@/shared/api/types'

export const cities: City[] = [
  { id: '01JCITYLKO0000000000000000', name: 'Lucknow', slug: 'lucknow', state: 'Uttar Pradesh' },
  { id: '01JCITYBRP0000000000000000', name: 'Balrampur', slug: 'balrampur', state: 'Uttar Pradesh' },
]

const loc = (name: string, pincode: string): Locality => ({
  id: `LOC${name.replace(/\W/g, '').toUpperCase()}`,
  name,
  slug: name.toLowerCase().replace(/\s+/g, '-'),
  pincode,
})

export const localities: Record<string, Locality[]> = {
  lucknow: [
    loc('Gomti Nagar', '226010'),
    loc('Hazratganj', '226001'),
    loc('Indira Nagar', '226016'),
    loc('Aliganj', '226024'),
    loc('Jankipuram', '226021'),
    loc('Vrindavan Yojana', '226029'),
    loc('Sushant Golf City', '226030'),
    loc('Aashiana', '226012'),
    loc('Mahanagar', '226006'),
  ],
  balrampur: [loc('Civil Lines', '271201'), loc('Tulsipur', '271208'), loc('Pahalwara', '271201'), loc('Station Road', '271201')],
}

const HUES: Array<[string, string]> = [
  ['#1e3a8a', '#3b82f6'],
  ['#134e4a', '#14b8a6'],
  ['#4c1d95', '#8b5cf6'],
  ['#7c2d12', '#f59e0b'],
  ['#831843', '#ec4899'],
  ['#1e293b', '#64748b'],
]

/** Inline SVG placeholder (gradient + building outline) — no external image requests. */
function image(seed: number, _label: string, w = 800, h = 600): string {
  const [from, to] = HUES[seed % HUES.length]!
  const s = Math.min(w, h) / 5
  const x = w / 2 - s
  const y = h / 2 - s * 0.9
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">
<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${from}"/><stop offset="1" stop-color="${to}"/></linearGradient></defs>
<rect width="100%" height="100%" fill="url(#g)"/>
<g fill="none" stroke="#fff" stroke-opacity=".55" stroke-width="${s / 18}" stroke-linejoin="round">
<path d="M${x} ${y + s * 0.8} L${x + s} ${y} L${x + 2 * s} ${y + s * 0.8} V${y + 1.9 * s} H${x} Z"/>
<rect x="${x + s * 0.8}" y="${y + s * 1.2}" width="${s * 0.4}" height="${s * 0.7}"/>
</g></svg>`
  return `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`
}

const TYPES: PropertyType[] = ['APARTMENT', 'INDEPENDENT_HOUSE', 'PLOT', 'VILLA', 'BUILDER_FLOOR', 'SHOP', 'OFFICE']
const NAMES = ['Ramesh Kumar', 'Anita Verma', 'Sharma Realty', 'Mohd. Arif', 'Pooja Singh']
const DAY = 86_400_000
const NOW = Date.UTC(2026, 11, 3)

function makeProperty(i: number): PropertyDetail {
  const city = cities[i % 5 === 0 ? 1 : 0]!
  const locs = localities[city.slug!]!
  const locality = locs[i % locs.length]!
  const propertyType = TYPES[i % TYPES.length]!
  const residential = ['APARTMENT', 'INDEPENDENT_HOUSE', 'VILLA', 'BUILDER_FLOOR'].includes(propertyType)
  const isRent = i % 3 === 0
  const bedrooms = residential ? (i % 4) + 1 : undefined
  const isLand = propertyType === 'PLOT'
  const area = isLand && city.slug === 'balrampur'
    ? { value: 2, unit: 'BIGHA' as const, sqft: 54_450 }
    : { value: 600 + (i % 7) * 250, unit: 'SQFT' as const, sqft: 600 + (i % 7) * 250 }
  const price = isRent ? 8_000 + (i % 8) * 3_500 : 2_500_000 + (i % 11) * 1_150_000
  const id = `01JPROP${String(i).padStart(19, '0')}`
  const posterType = i % 2 === 0 ? ('OWNER' as const) : ('BROKER' as const)
  const headline = `${bedrooms ? `${bedrooms} BHK ` : ''}${propertyType.replace('_', ' ').toLowerCase()}`
  const title = `${headline.replace(/^./, (c) => c.toUpperCase())} in ${locality.name}`

  return {
    id,
    slug: title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/-$/, ''),
    title,
    transactionType: isRent ? 'RENT' : 'SALE',
    propertyType,
    status: i === 7 ? 'SOLD' : 'ACTIVE',
    price,
    area,
    bedrooms,
    city,
    locality,
    coverImageUrl: image(i + Math.floor(i / 6), title.slice(0, 22), 640, 360),
    posterType,
    isFeatured: i % 6 === 1,
    ...(i % 6 === 1 ? { featuredUntil: new Date(NOW + 10 * DAY).toISOString() } : {}),
    publishedAt: new Date(NOW - (i % 12) * DAY).toISOString(),
    description:
      `Well-maintained ${headline} in ${locality.name}, ${city.name}. Close to schools, markets and main road. ` +
      'Clear title, ready for registry. Contact for site visit. '.repeat(3),
    images: Array.from({ length: 3 + (i % 3) }, (_, k) => ({
      id: `${id}-IMG${k}`,
      urls: { thumb: image(i + k, `Photo ${k + 1}`, 160, 120), card: image(i + k, `Photo ${k + 1}`, 640, 480), large: image(i + k, `Photo ${k + 1}`) },
      isCover: k === 0,
    })),
    amenities: [
      ['LIFT', 'Lift'], ['PARKING', 'Parking'], ['POWER_BACKUP', 'Power backup'], ['SECURITY', '24×7 Security'],
      ['GYM', 'Gym'], ['PARK', 'Park'], ['WATER_SUPPLY', '24×7 Water'], ['CCTV', 'CCTV'],
    ].slice(0, residential ? 8 : 3).map(([code, label]) => ({ code, label })),
    details: {
      transactionType: isRent ? 'RENT' : 'SALE',
      propertyType,
      title,
      citySlug: city.slug!,
      localitySlug: locality.slug!,
      price,
      area,
      showExactLocation: false,
      priceNegotiable: i % 2 === 1,
      bathrooms: bedrooms ? Math.max(1, bedrooms - 1) : undefined,
      floorNumber: propertyType === 'APARTMENT' ? (i % 9) + 1 : undefined,
      totalFloors: propertyType === 'APARTMENT' ? 12 : undefined,
      furnishing: residential ? (['UNFURNISHED', 'SEMI_FURNISHED', 'FURNISHED'] as const)[i % 3] : undefined,
      securityDeposit: isRent ? price * 2 : undefined,
    },
    poster: {
      name: NAMES[i % NAMES.length],
      type: posterType,
      brokerVerified: posterType === 'BROKER' && i % 3 !== 0,
      agencyName: posterType === 'BROKER' ? 'Awadh Properties' : undefined,
    },
    version: 1,
    expiresAt: new Date(NOW + (80 - (i % 12)) * DAY).toISOString(),
  }
}

/** Phones of the seeded non-public listings' posters (listing id → phone). */
export const MOCK_OWNER_PHONE = '+919876543210' // the default test login (Asha Verma)
export const MOCK_ADMIN_POSTER = '+919999900000' // the mock admin, for the self-moderation case

function seeded(i: number, status: PropertyStatus, title: string, extra: Partial<PropertyDetail> = {}): PropertyDetail {
  const p = makeProperty(i)
  return { ...p, title, slug: title.toLowerCase().replace(/[^a-z0-9]+/g, '-'), status, publishedAt: undefined, details: { ...p.details!, title }, ...extra }
}

/** Seeded review-queue and poster-side listings (not ACTIVE, so search results are unchanged). */
function extras(): Array<[PropertyDetail, string]> {
  return [
    [seeded(49, 'PENDING_REVIEW', '2 BHK apartment near Jankipuram park'), '+919800000049'],
    [seeded(50, 'PENDING_REVIEW', 'Corner shop on Pahalwara main road'), '+919800000050'],
    [seeded(53, 'PENDING_REVIEW', 'Admin test flat in Hazratganj for sale'), MOCK_ADMIN_POSTER],
    [seeded(57, 'SUSPENDED', 'Builder floor near Jankipuram crossing'), '+919800000057', ],
    [
      seeded(58, 'REJECTED', 'Two bedroom flat near Aashiana park', {
        rejectionReason: 'POOR_PHOTOS',
        rejectionNote: 'Photos are blurry; please add clear photos of every room.',
      }),
      MOCK_OWNER_PHONE,
    ],
    [seeded(59, 'EXPIRED', 'Independent house in Mahanagar colony', { expiresAt: new Date(NOW - 2 * DAY).toISOString() }), MOCK_OWNER_PHONE],
  ]
}

function seed(): PropertyDetail[] {
  return [...Array.from({ length: 48 }, (_, i) => makeProperty(i + 1)), ...extras().map(([p]) => p)]
}

export const properties: PropertyDetail[] = seed()
export const seedOwners = (): Map<string, string> => new Map(extras().map(([p, phone]) => [p.id!, phone]))
/** Restores the seeded listings (tests mutate statuses). */
export function resetProperties() {
  properties.splice(0, properties.length, ...seed())
}

/** PropertyDetail → PropertySummary (drops detail-only fields, like the backend). */
export function toSummary(p: PropertyDetail): PropertySummary {
  const { description: _d, images: _i, amenities: _a, details: _x, poster: _p, rejectionReason: _r, rejectionNote: _n, expiresAt: _e, ...summary } = p
  return summary
}
