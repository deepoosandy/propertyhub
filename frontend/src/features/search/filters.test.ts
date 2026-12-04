import { activeFilterCount, parseFilters, toParams } from './filters'

it('round-trips filters through URL params and drops invalid values', () => {
  const f = parseFilters(
    new URLSearchParams('transactionType=RENT&propertyTypes=APARTMENT,BOGUS&bedrooms=2,x&minPrice=-5&maxPrice=20000&sort=NOPE'),
  )
  expect(f).toMatchObject({ transactionType: 'RENT', propertyTypes: ['APARTMENT'], bedrooms: [2], maxPrice: 20000, sort: 'RELEVANCE' })
  expect(f.minPrice).toBeUndefined()
  expect(toParams(f).toString()).toBe('transactionType=RENT&propertyTypes=APARTMENT&bedrooms=2&maxPrice=20000')
  expect(activeFilterCount(f)).toBe(3)
})
