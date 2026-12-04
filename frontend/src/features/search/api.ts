import { useInfiniteQuery } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { PropertySummaryPage } from '@/shared/api/types'
import type { SearchFilters } from './filters'

export const PAGE_SIZE = 20

export function useSearch(city: string | undefined, f: SearchFilters) {
  return useInfiniteQuery({
    queryKey: ['search', city, f],
    queryFn: ({ pageParam, signal }) =>
      http<PropertySummaryPage>('/properties', {
        signal,
        query: {
          city,
          transactionType: f.transactionType,
          propertyTypes: f.propertyTypes,
          localities: f.localities,
          bedrooms: f.bedrooms,
          minPrice: f.minPrice,
          maxPrice: f.maxPrice,
          minAreaSqft: f.minAreaSqft,
          maxAreaSqft: f.maxAreaSqft,
          furnishing: f.furnishing,
          posterType: f.posterType,
          q: f.q,
          sort: f.sort,
          page: pageParam,
          size: PAGE_SIZE,
        },
      }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    enabled: !!city,
    placeholderData: (prev) => prev,
  })
}
