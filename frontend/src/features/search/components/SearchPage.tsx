import { useEffect, useMemo, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { PropertyCard, PropertyCardSkeleton } from '@/features/listings'
import { lastCity, useCities, useLocalities } from '@/features/locations'
import { ApiError } from '@/shared/api/http'
import { errorMessage } from '@/shared/lib/errors'
import { formatPrice, PROPERTY_TYPE_LABEL } from '@/shared/lib/format'
import { CATEGORIES, CATEGORY_LABEL, categoryFilters, detectCategory } from '@/shared/lib/searchCategories'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, Chip, EmptyState, ErrorState, Tabs, cx } from '@/shared/ui'
import { useSearch } from '../api'
import { activeFilterCount, parseFilters, SORT_LABEL, SORTS, toParams, type SearchFilters, type Sort } from '../filters'
import { EMPTY_FILTERS, FiltersForm, FiltersSheet } from './FiltersSheet'

const SEARCH_ERRORS: Record<string, string> = {
  INVALID_RANGE: 'The minimum is higher than the maximum. Adjust the budget or area range.',
}

export function SearchPage() {
  const { city = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const filters = useMemo(() => parseFilters(params), [params])
  const [filtersOpen, setFiltersOpen] = useState(false)
  const cities = useCities()
  const localities = useLocalities(city)
  const search = useSearch(city, filters)

  const cityName = cities.data?.find((c) => c.slug === city)?.name ?? city
  const purpose = filters.transactionType === 'RENT' ? 'Rent' : 'Sale'
  useDocumentTitle(`Properties for ${purpose} in ${cityName}`)
  const cityExists = !!cities.data?.some((c) => c.slug === city)
  useEffect(() => {
    if (cityExists) lastCity.set(city)
  }, [city, cityExists])

  const apply = (next: SearchFilters) => {
    setParams(toParams(next))
    setFiltersOpen(false)
  }
  const localityName = (slug: string) => localities.data?.find((l) => l.slug === slug)?.name ?? slug

  const category = detectCategory(filters)
  const tabOwnsTypes = category === 'COMMERCIAL' || category === 'PLOT'
  const chips: Array<{ label: string; remove: () => void }> = [
    ...filters.localities.map((s) => ({ label: localityName(s), remove: () => apply({ ...filters, localities: filters.localities.filter((x) => x !== s) }) })),
    // Commercial / Plot tabs own their property types, so those aren't repeated as chips.
    ...(tabOwnsTypes ? [] : filters.propertyTypes).map((t) => ({ label: PROPERTY_TYPE_LABEL[t], remove: () => apply({ ...filters, propertyTypes: filters.propertyTypes.filter((x) => x !== t) }) })),
    ...filters.bedrooms.map((b) => ({ label: `${b} BHK`, remove: () => apply({ ...filters, bedrooms: filters.bedrooms.filter((x) => x !== b) }) })),
  ]
  if (filters.minPrice !== undefined || filters.maxPrice !== undefined) {
    const tx = filters.transactionType ?? 'SALE'
    const min = filters.minPrice !== undefined ? formatPrice(filters.minPrice, tx) : 'Any'
    const max = filters.maxPrice !== undefined ? formatPrice(filters.maxPrice, tx) : 'Any'
    chips.push({ label: `${min} – ${max}`, remove: () => apply({ ...filters, minPrice: undefined, maxPrice: undefined }) })
  }
  if (filters.minAreaSqft !== undefined || filters.maxAreaSqft !== undefined) {
    chips.push({
      label: `${filters.minAreaSqft ?? 0}–${filters.maxAreaSqft ?? '∞'} sq ft`,
      remove: () => apply({ ...filters, minAreaSqft: undefined, maxAreaSqft: undefined }),
    })
  }
  if (filters.furnishing) chips.push({ label: filters.furnishing.replace('_', '-').toLowerCase(), remove: () => apply({ ...filters, furnishing: undefined }) })
  if (filters.posterType) chips.push({ label: filters.posterType === 'OWNER' ? 'Owner' : 'Broker', remove: () => apply({ ...filters, posterType: undefined }) })
  if (filters.q) chips.push({ label: `"${filters.q}"`, remove: () => apply({ ...filters, q: undefined }) })

  const clearAll = () => apply(EMPTY_FILTERS(filters))
  const items = search.data?.pages.flatMap((p) => p.items ?? []) ?? []
  const total = search.data?.pages[0]?.totalItems
  const count = activeFilterCount(filters) - (tabOwnsTypes ? filters.propertyTypes.length : 0)

  if (search.error instanceof ApiError && search.error.status === 404) {
    return (
      <EmptyState
        title="City not available"
        hint="We're not live in this city yet."
        action={<Link to="/" className="text-primary-600 underline">Choose a city</Link>}
      />
    )
  }
  return (
    <div className="mx-auto max-w-7xl lg:grid lg:grid-cols-[288px_1fr] lg:gap-8 lg:px-6">
      {/* Desktop: filters always visible; changes apply immediately. */}
      <aside aria-label="Filters" className="hidden lg:block">
        <div className="sticky top-14 max-h-[calc(100dvh-3.5rem)] overflow-y-auto py-6 pr-1">
          <div className="rounded-lg border border-line-200 bg-white p-4 shadow-card">
            <div className="mb-4 flex items-center justify-between">
              <h2 className="text-title font-semibold text-ink-900">Filters</h2>
              {count > 0 && (
                <button type="button" className="text-meta font-medium text-primary-600" onClick={clearAll}>
                  Clear all
                </button>
              )}
            </div>
            <FiltersForm city={city} value={filters} onChange={apply} />
          </div>
        </div>
      </aside>

      <div className="min-w-0">
        <div className="sticky top-14 z-10 border-b border-line-200 bg-surface-50/95 px-4 pt-4 backdrop-blur lg:px-0">
          <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-2">
            <div className="min-w-0">
              <h1 className="text-title font-bold text-ink-900 md:text-display">Properties in {cityName}</h1>
              {total !== undefined && (
                <p className="text-meta text-ink-500" aria-live="polite">
                  {total.toLocaleString('en-IN')} {total === 1 ? 'property' : 'properties'} found
                </p>
              )}
            </div>
            <div className="flex shrink-0 gap-2">
              <Button variant="secondary" className="lg:hidden" onClick={() => setFiltersOpen(true)}>
                Filters{count > 0 && ` (${count})`}
              </Button>
              <label className="sr-only" htmlFor="sort">Sort by</label>
              <select
                id="sort"
                className="h-11 rounded-md border border-line-200 bg-white px-3 text-meta"
                value={filters.sort}
                onChange={(e) => apply({ ...filters, sort: e.target.value as Sort })}
              >
                {SORTS.map((s) => (
                  <option key={s} value={s}>{SORT_LABEL[s]}</option>
                ))}
              </select>
            </div>
          </div>
          <Tabs
            className="mt-3 border-b-0"
            label="Property category"
            value={category}
            options={CATEGORIES.map((c) => ({ value: c, label: CATEGORY_LABEL[c] }))}
            onChange={(c) => apply({ ...filters, ...categoryFilters(c), minPrice: undefined, maxPrice: undefined })}
          />
        </div>

        <div className="px-4 py-4 lg:px-0">
          {chips.length > 0 && (
            <div className="-mx-4 mb-4 flex gap-2 overflow-x-auto px-4 pb-1 lg:mx-0 lg:flex-wrap lg:px-0">
              {chips.map((c) => (
                <Chip key={c.label} onRemove={c.remove}>{c.label}</Chip>
              ))}
              <button type="button" className="shrink-0 px-2 text-meta text-primary-600 lg:hidden" onClick={clearAll}>
                Clear all
              </button>
            </div>
          )}

          {search.isPending ? (
            <div className="grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
              {Array.from({ length: 6 }, (_, i) => <PropertyCardSkeleton key={i} />)}
            </div>
          ) : search.isError && items.length === 0 ? (
            <ErrorState message={errorMessage(search.error, SEARCH_ERRORS)} onRetry={() => void search.refetch()} />
          ) : items.length === 0 ? (
            <EmptyState
              title="No properties match these filters"
              hint="Try removing a filter or widening your budget."
              action={count > 0 && <Button variant="secondary" onClick={clearAll}>Clear filters</Button>}
            />
          ) : (
            <>
              <div className={cx('grid gap-5 sm:grid-cols-2 xl:grid-cols-3', search.isPlaceholderData && 'opacity-50')}>
                {items.map((p) => <PropertyCard key={p.id} property={p} />)}
              </div>
              {search.isFetchNextPageError && (
                <p role="alert" className="mt-4 text-center text-meta text-danger-600">
                  {errorMessage(search.error, SEARCH_ERRORS)}
                </p>
              )}
              {search.hasNextPage && (
                <div className="mt-8 flex justify-center">
                  <Button variant="secondary" loading={search.isFetchingNextPage} onClick={() => void search.fetchNextPage()}>
                    {search.isFetchNextPageError ? 'Retry' : 'Load more'}
                  </Button>
                </div>
              )}
            </>
          )}
        </div>
      </div>

      {filtersOpen && (
        <FiltersSheet open city={city} value={filters} onApply={apply} onClose={() => setFiltersOpen(false)} />
      )}
    </div>
  )
}
