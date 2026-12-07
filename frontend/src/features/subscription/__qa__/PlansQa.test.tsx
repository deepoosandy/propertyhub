import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router'
import { server } from '@/mocks/node'
import { mockPlan, replaceMockPlan } from '@/mocks/plans'
import { ApiError } from '@/shared/api/http'
import type { Plan } from '@/shared/api/types'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'
import { PlanLimitMessage } from '../PlanLimitMessage'
import { formatRupees, termPricePaise, termPrices } from '../pricing'

const BROKER = '9999900002'
const card = (name: string) => screen.findByRole('article', { name: new RegExp(`^${name}`) })
const limitError = (code: string, limit?: number) =>
  new ApiError(409, { type: 'about:blank', title: code, status: 409, code, ...(limit === undefined ? {} : { limit }) } as never)

describe('pricing maths (QA)', () => {
  it('formats ₹0, lakhs with Indian grouping and rounds paise to the rupee', () => {
    expect(formatRupees(0)).toBe('₹0')
    expect(formatRupees(10_000_000)).toBe('₹1,00,000')
    expect(formatRupees(29_950)).toBe('₹300')
  })
  it('rounds discounted term prices to the whole rupee', () => {
    // 999.50 × 3 × 0.9 = 2698.65 → ₹2,699
    expect(termPricePaise(99_950, 3, 10)).toBe(269_900)
    // 2499 × 12 × 0.8 = 23990.4 → ₹23,990
    expect(termPricePaise(249_900, 12, 20)).toBe(2_399_000)
  })
  it('shows no term prices for add-ons even with a discount, nor for a discount of 0', () => {
    const addOn = { ...mockPlan('OWNER_EXTRA_LISTING')!, quarterlyDiscountPct: 10 } as Plan
    expect(termPrices(addOn)).toEqual([])
    const pro = { ...mockPlan('BROKER_PRO')!, quarterlyDiscountPct: 0 } as Plan
    expect(termPrices(pro).map((t) => t.label)).toEqual(['year'])
  })
})

describe('pricing page (QA)', () => {
  it('opens the Brokers tab from ?for=broker; the Owners tab has no launch banner and Free shows no GST', async () => {
    const user = userEvent.setup()
    renderRoute('/pricing?for=broker')
    expect(await screen.findByRole('tab', { name: 'Brokers' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByText('Verified brokers get Pro free during launch')).toBeInTheDocument()
    expect(within(await card('Starter')).getByRole('link', { name: 'Get started' })).toHaveAttribute('href', '/account#broker')
    await user.click(screen.getByRole('tab', { name: 'Owners' }))
    const free = await card('Free')
    expect(free).toHaveTextContent('Free')
    expect(free).not.toHaveTextContent('GST')
    expect(free).not.toHaveTextContent('/ quarter')
    expect(screen.queryByText('Verified brokers get Pro free during launch')).not.toBeInTheDocument()
  })

  it('never calls checkout or any write endpoint: paid items are disabled "Coming soon"', async () => {
    const writes: string[] = []
    server.events.on('request:start', ({ request }) => {
      // The app restores the session on start (POST /auth/refresh); that is not a purchase or a write.
      if (/\/auth\/refresh$/.test(new URL(request.url).pathname)) return
      if (request.method !== 'GET' || /checkout|payment/i.test(request.url)) writes.push(`${request.method} ${request.url}`)
    })
    const user = userEvent.setup()
    renderRoute('/pricing?for=broker')
    const buttons = await within(await card('Business')).findAllByRole('button', { name: 'Coming soon' })
    for (const b of buttons) {
      expect(b).toBeDisabled()
      await user.click(b)
    }
    await user.click(screen.getByRole('tab', { name: 'Owners' }))
    for (const b of await within(await card('Featured boost')).findAllByRole('button', { name: 'Coming soon' })) await user.click(b)
    expect(writes).toEqual([])
  })

  it('shows the empty state when no plans are on offer', async () => {
    server.use(http.get('*/plans', () => HttpResponse.json([])))
    renderRoute('/pricing')
    expect(await screen.findByText('No plans on offer right now')).toBeInTheDocument()
  })
})

describe('plan limit message (QA)', () => {
  const show = (e: unknown) => render(<MemoryRouter><p role="alert"><PlanLimitMessage error={e} /></p></MemoryRouter>)
  it('uses singular and plural listing copy with the limit', () => {
    show(limitError('LISTING_LIMIT_REACHED', 1))
    expect(screen.getByRole('alert')).toHaveTextContent("You've reached your plan's limit of 1 active listing. See plans")
  })
  it('uses the plural with a larger limit and links to /pricing', () => {
    show(limitError('LISTING_LIMIT_REACHED', 25))
    expect(screen.getByRole('alert')).toHaveTextContent("You've reached your plan's limit of 25 active listings.")
    expect(screen.getByRole('link', { name: 'See plans' })).toHaveAttribute('href', '/pricing')
  })
  it('handles a lead limit Problem without the limit member', () => {
    show(limitError('LEAD_LIMIT_REACHED'))
    expect(screen.getByRole('alert')).toHaveTextContent('open leads. Close or archive some, or upgrade.')
    expect(screen.getByRole('link', { name: 'See plans' })).toHaveAttribute('href', '/pricing?for=broker')
  })
  it('renders nothing for other errors', () => {
    show(new ApiError(409, { type: 'about:blank', title: 'x', status: 409, code: 'LEAD_DUPLICATE' } as never))
    expect(screen.getByRole('alert')).toBeEmptyDOMElement()
  })
})

describe('my plan card (QA)', () => {
  it('shows usage over the limit in the danger colour with a clamped progress bar', async () => {
    server.use(
      http.get('*/me/subscription', () =>
        HttpResponse.json({ plan: mockPlan('OWNER_FREE'), status: 'ACTIVE', source: 'FREE', usage: { activeListings: 2, openLeads: 0 } }),
      ),
    )
    const user = userEvent.setup()
    renderRoute('/account')
    await loginAs(user)
    const plan = await screen.findByRole('region', { name: 'My plan' })
    const used = await within(plan).findByText('2 / 1')
    expect(used.className).toContain('text-danger-600')
    expect(within(plan).getByRole('progressbar', { name: 'Active listings' })).toHaveAttribute('aria-valuenow', '1')
    expect(within(plan).queryByText(/Free until/)).not.toBeInTheDocument()
    expect(within(plan).getByText('Free', { selector: 'span, div' })).toBeInTheDocument()
  })

  it('shows an inline error with a working Retry while the rest of the account page stays usable', async () => {
    let calls = 0
    server.use(
      http.get('*/me/subscription', () => {
        calls += 1
        if (calls === 1) return HttpResponse.json({ status: 500, title: 'Server error' }, { status: 500 })
        return HttpResponse.json({ plan: mockPlan('OWNER_FREE'), status: 'ACTIVE', source: 'FREE', usage: { activeListings: 0, openLeads: 0 } })
      }),
    )
    const user = userEvent.setup()
    renderRoute('/account')
    await loginAs(user)
    const plan = await screen.findByRole('region', { name: 'My plan' })
    await within(plan).findByRole('alert')
    expect(screen.getByRole('heading', { name: 'Broker profile' })).toBeInTheDocument()
    await user.click(within(plan).getByRole('button', { name: 'Retry' }))
    expect(await within(plan).findByText('0 / 1')).toBeInTheDocument()
  })

  it('a verified broker at the open-lead limit sees the lead bar full', async () => {
    replaceMockPlan({ ...mockPlan('BROKER_PRO')!, maxOpenLeads: 1 })
    const user = userEvent.setup()
    renderRoute('/account')
    await loginNamed(user, BROKER)
    const plan = await screen.findByRole('region', { name: 'My plan' })
    const bar = await within(plan).findByRole('progressbar', { name: 'Open leads' })
    await waitFor(() => expect(bar).toHaveAttribute('aria-valuemax', '1'))
  })
})
