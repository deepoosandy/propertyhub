import type { Furnishing, PosterType, PropertyType, TransactionType } from '@/shared/api/types'

export const SORTS = ['RELEVANCE', 'NEWEST', 'PRICE_ASC', 'PRICE_DESC'] as const
export type Sort = (typeof SORTS)[number]

export const SORT_LABEL: Record<Sort, string> = {
  RELEVANCE: 'Relevance',
  NEWEST: 'Newest',
  PRICE_ASC: 'Price: low to high',
  PRICE_DESC: 'Price: high to low',
}

export const PROPERTY_TYPES: PropertyType[] = [
  'APARTMENT',
  'INDEPENDENT_HOUSE',
  'VILLA',
  'BUILDER_FLOOR',
  'PLOT',
  'SHOP',
  'OFFICE',
  'WAREHOUSE',
  'SHOWROOM',
  'AGRICULTURAL_LAND',
]
const FURNISHINGS: Furnishing[] = ['UNFURNISHED', 'SEMI_FURNISHED', 'FURNISHED']
const POSTERS: PosterType[] = ['OWNER', 'BROKER']

/** Search filters; mirrors GET /properties query params (city comes from the route). */
export interface SearchFilters {
  transactionType?: TransactionType
  propertyTypes: PropertyType[]
  localities: string[]
  bedrooms: number[]
  minPrice?: number
  maxPrice?: number
  minAreaSqft?: number
  maxAreaSqft?: number
  furnishing?: Furnishing
  posterType?: PosterType
  q?: string
  sort: Sort
}

const list = (v: string | null) => (v ? v.split(',').filter(Boolean) : [])
const num = (v: string | null) => {
  if (v === null || v === '') return undefined
  const n = Number(v)
  return Number.isFinite(n) && n >= 0 ? n : undefined
}
const oneOf = <T extends string>(v: string | null, allowed: readonly T[]) =>
  allowed.includes(v as T) ? (v as T) : undefined

export function parseFilters(params: URLSearchParams): SearchFilters {
  return {
    transactionType: oneOf(params.get('transactionType'), ['SALE', 'RENT'] as const),
    propertyTypes: list(params.get('propertyTypes')).filter((t): t is PropertyType => PROPERTY_TYPES.includes(t as PropertyType)),
    localities: list(params.get('localities')),
    bedrooms: list(params.get('bedrooms')).map(Number).filter((n) => Number.isInteger(n) && n >= 0),
    minPrice: num(params.get('minPrice')),
    maxPrice: num(params.get('maxPrice')),
    minAreaSqft: num(params.get('minAreaSqft')),
    maxAreaSqft: num(params.get('maxAreaSqft')),
    furnishing: oneOf(params.get('furnishing'), FURNISHINGS),
    posterType: oneOf(params.get('posterType'), POSTERS),
    q: params.get('q') || undefined,
    sort: oneOf(params.get('sort'), SORTS) ?? 'RELEVANCE',
  }
}

export function toParams(f: SearchFilters): URLSearchParams {
  const p = new URLSearchParams()
  const put = (k: string, v: string | number | undefined) => {
    if (v !== undefined && v !== '') p.set(k, String(v))
  }
  put('transactionType', f.transactionType)
  if (f.propertyTypes.length) p.set('propertyTypes', f.propertyTypes.join(','))
  if (f.localities.length) p.set('localities', f.localities.join(','))
  if (f.bedrooms.length) p.set('bedrooms', f.bedrooms.join(','))
  put('minPrice', f.minPrice)
  put('maxPrice', f.maxPrice)
  put('minAreaSqft', f.minAreaSqft)
  put('maxAreaSqft', f.maxAreaSqft)
  put('furnishing', f.furnishing)
  put('posterType', f.posterType)
  put('q', f.q)
  if (f.sort !== 'RELEVANCE') p.set('sort', f.sort)
  return p
}

/** Count of active filters (excluding Buy/Rent and sort, which are always visible). */
export function activeFilterCount(f: SearchFilters): number {
  return (
    f.propertyTypes.length +
    f.localities.length +
    f.bedrooms.length +
    (f.minPrice !== undefined || f.maxPrice !== undefined ? 1 : 0) +
    (f.minAreaSqft !== undefined || f.maxAreaSqft !== undefined ? 1 : 0) +
    (f.furnishing ? 1 : 0) +
    (f.posterType ? 1 : 0) +
    (f.q ? 1 : 0)
  )
}

/** Budget presets (UI convenience steps, not business rules). */
export const BUDGET_STEPS: Record<TransactionType, number[]> = {
  SALE: [1_000_000, 2_000_000, 3_000_000, 4_000_000, 5_000_000, 7_500_000, 10_000_000, 15_000_000, 20_000_000, 30_000_000, 50_000_000],
  RENT: [5_000, 10_000, 15_000, 20_000, 30_000, 50_000, 100_000],
}

export const BEDROOM_OPTIONS = [1, 2, 3, 4, 5]
export const FURNISHING_OPTIONS = FURNISHINGS
