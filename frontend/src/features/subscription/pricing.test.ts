import { describe, expect, it } from 'vitest'
import type { Plan } from '@/shared/api/types'
import { formatRupees, planFeatures, termPricePaise, termPrices } from './pricing'

const pro: Plan = {
  code: 'BROKER_PRO', audience: 'BROKER', kind: 'PLAN', name: 'Pro', pricePaise: 99900, durationDays: 30,
  quarterlyDiscountPct: 10, yearlyDiscountPct: 20, maxActiveListings: 25, maxOperatingCities: 3,
  crmEnabled: true, smsReminders: true, dailySummarySms: true, featuredPerMonth: 2, priorityReview: false,
}

describe('plan price maths', () => {
  it('formats paise as whole rupees with Indian grouping', () => {
    expect(formatRupees(99900)).toBe('₹999')
    expect(formatRupees(249900)).toBe('₹2,499')
    expect(formatRupees(12345600)).toBe('₹1,23,456')
  })

  it('applies the term discount and rounds to the rupee', () => {
    expect(termPricePaise(99900, 3, 10)).toBe(269700) // 2697.3 → 2697
    expect(termPricePaise(99900, 12, 20)).toBe(959000) // 9590.4 → 9590
    expect(termPricePaise(249900, 12, 20)).toBe(2399000) // 23990.4 → 23990
    expect(termPricePaise(100, 3, 50)).toBe(200) // 1.5 → 2
  })

  it('lists term prices only for paid plans with a discount', () => {
    expect(termPrices(pro)).toEqual([
      { label: 'quarter', paise: 269700, discountPct: 10 },
      { label: 'year', paise: 959000, discountPct: 20 },
    ])
    expect(termPrices({ ...pro, pricePaise: 0 })).toEqual([])
    expect(termPrices({ ...pro, yearlyDiscountPct: 0 })).toHaveLength(1)
    expect(termPrices({ ...pro, kind: 'ADD_ON' })).toEqual([])
  })

  it('shows absent limits as unlimited', () => {
    expect(planFeatures(pro)).toContain('CRM with unlimited open leads')
    expect(planFeatures({ ...pro, maxOperatingCities: undefined })).toContain('All cities')
    expect(planFeatures({ ...pro, maxOpenLeads: 50 })).toContain('CRM with 50 open leads')
  })
})
