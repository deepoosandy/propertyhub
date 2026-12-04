import { formatArea, formatHeadline, formatPosted, formatPrice, propertyPath } from './format'

describe('formatPrice', () => {
  it.each([
    [85_000, '₹85,000'],
    [4_500_000, '₹45 L'],
    [6_250_000, '₹62.5 L'],
    [12_500_000, '₹1.25 Cr'],
    [10_000_000, '₹1 Cr'],
  ])('sale %i → %s', (price, expected) => {
    expect(formatPrice(price)).toBe(expected)
  })

  it('formats rent as monthly with Indian grouping', () => {
    expect(formatPrice(118_000, 'RENT')).toBe('₹1,18,000/month')
  })
})

describe('formatArea', () => {
  it('shows sqft as-is', () => {
    expect(formatArea({ value: 1150, unit: 'SQFT', sqft: 1150 })).toBe('1,150 sq ft')
  })
  it('adds API-provided sqft equivalent for local units', () => {
    expect(formatArea({ value: 2, unit: 'BIGHA', sqft: 54_450 })).toBe('2 Bigha · ≈ 54,450 sq ft')
  })
})

describe('formatHeadline', () => {
  it('includes BHK when bedrooms known', () => {
    expect(formatHeadline({ bedrooms: 2, propertyType: 'APARTMENT' })).toBe('2 BHK Apartment')
    expect(formatHeadline({ propertyType: 'PLOT' })).toBe('Plot')
  })
})

describe('formatPosted', () => {
  const now = new Date('2026-12-03T10:00:00Z')
  it('is relative within a week', () => {
    expect(formatPosted('2026-12-03T05:00:00Z', now)).toBe('Posted today')
    expect(formatPosted('2026-11-30T10:00:00Z', now)).toBe('Posted 3 days ago')
  })
  it('is absolute after a week', () => {
    expect(formatPosted('2026-11-12T10:00:00Z', now)).toBe('Posted 12 Nov 2026')
  })
})

it('builds canonical property path', () => {
  expect(
    propertyPath({ id: 'ABC', slug: '2-bhk-flat', city: { slug: 'lucknow' }, locality: { slug: 'gomti-nagar' } }),
  ).toBe('/lucknow/gomti-nagar/property/2-bhk-flat-ABC')
})
