import type { PropertyType, TransactionType } from '@/shared/api/types'

/**
 * Buy | Rent | Commercial | Plot tabs: UI shortcuts that preset existing search filters.
 * They add no business rules; the API still receives plain transactionType / propertyTypes.
 */
export type SearchCategory = 'BUY' | 'RENT' | 'COMMERCIAL' | 'PLOT'

export const COMMERCIAL_TYPES: PropertyType[] = ['SHOP', 'OFFICE', 'WAREHOUSE', 'SHOWROOM']
export const PLOT_TYPES: PropertyType[] = ['PLOT', 'AGRICULTURAL_LAND']

export const CATEGORY_LABEL: Record<SearchCategory, string> = {
  BUY: 'Buy',
  RENT: 'Rent',
  COMMERCIAL: 'Commercial',
  PLOT: 'Plot',
}

export const CATEGORIES = Object.keys(CATEGORY_LABEL) as SearchCategory[]

export function categoryFilters(c: SearchCategory): { transactionType?: TransactionType; propertyTypes: PropertyType[] } {
  switch (c) {
    case 'BUY':
      return { transactionType: 'SALE', propertyTypes: [] }
    case 'RENT':
      return { transactionType: 'RENT', propertyTypes: [] }
    case 'COMMERCIAL':
      return { transactionType: undefined, propertyTypes: COMMERCIAL_TYPES }
    case 'PLOT':
      return { transactionType: 'SALE', propertyTypes: PLOT_TYPES }
  }
}

const sameSet = (a: PropertyType[], b: PropertyType[]) => a.length === b.length && a.every((t) => b.includes(t))

export function detectCategory(f: { transactionType?: TransactionType; propertyTypes: PropertyType[] }): SearchCategory {
  if (sameSet(f.propertyTypes, COMMERCIAL_TYPES)) return 'COMMERCIAL'
  if (sameSet(f.propertyTypes, PLOT_TYPES)) return 'PLOT'
  return f.transactionType === 'RENT' ? 'RENT' : 'BUY'
}

/** Query string for a category, e.g. "transactionType=SALE&propertyTypes=PLOT,AGRICULTURAL_LAND". */
export function categoryQuery(c: SearchCategory): URLSearchParams {
  const f = categoryFilters(c)
  const p = new URLSearchParams()
  if (f.transactionType) p.set('transactionType', f.transactionType)
  if (f.propertyTypes.length) p.set('propertyTypes', f.propertyTypes.join(','))
  return p
}
