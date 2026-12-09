// QA T-027c / T-031: purchase edge cases not covered by Purchase.test.tsx (docs/design/screens/checkout.md).
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { properties } from '@/mocks/data'
import { setMockOwner } from '@/mocks/listings'
import { server } from '@/mocks/node'
import { setMockGatewayKey, setMockLaunchOffer } from '@/mocks/plans'
import type { UserProfile } from '@/shared/api/types'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'
import { isVerifiedBroker } from '../audience'
import { RAZORPAY_SCRIPT, type RazorpayOptions } from '../razorpay'

const BROKER = '9999900002'
const BROKER_PHONE = '+919999900002'
const DAY = 24 * 60 * 60 * 1000
const card = (name: string) => screen.findByRole('article', { name: new RegExp(`^${name}`) })
const sheet = (name: string) => screen.findByRole('dialog', { name })
const scriptTags = () => document.querySelectorAll(`script[src="${RAZORPAY_SCRIPT}"]`)
const problem = (status: number, code: string) =>
  HttpResponse.json({ type: 'about:blank', title: code, status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } })

afterEach(() => {
  delete window.Razorpay
  scriptTags().forEach((s) => s.remove())
  vi.restoreAllMocks()
})

async function loginTo(path: string, phone?: string) {
  const user = userEvent.setup()
  renderRoute(`/login?next=${encodeURIComponent(path)}`)
  if (phone) await loginNamed(user, phone)
  else await loginAs(user)
  return user
}

async function openBuy(user: ReturnType<typeof userEvent.setup>, planName: string) {
  await user.click(within(await card(planName)).getByRole('button', { name: 'Buy' }))
  return sheet(`Buy ${planName}`)
}

function payingRazorpay() {
  window.Razorpay = class {
    private readonly o: RazorpayOptions
    constructor(o: RazorpayOptions) {
      this.o = o
    }
    open() {
      this.o.handler({ razorpay_payment_id: 'pay_qa_secret', razorpay_order_id: this.o.order_id, razorpay_signature: 'sig_qa_secret' })
    }
    on() {}
  }
}

describe('audience gating (display only)', () => {
  const broker = (verificationStatus: string): UserProfile =>
    ({ id: 'u', phone: '+919000000000', roles: ['USER', 'BROKER'], brokerProfile: { agencyName: 'A', operatingCities: ['lucknow'], verificationStatus } }) as UserProfile
  it('treats only VERIFIED brokers as brokers; pending, rejected, owners and logged-out users are not', () => {
    expect(isVerifiedBroker(broker('VERIFIED'))).toBe(true)
    expect(isVerifiedBroker(broker('PENDING'))).toBe(false)
    expect(isVerifiedBroker(broker('REJECTED'))).toBe(false)
    expect(isVerifiedBroker({ id: 'o', phone: '+919000000001', roles: ['USER'] } as UserProfile)).toBe(false)
    expect(isVerifiedBroker(null)).toBe(false)
    expect(isVerifiedBroker(undefined)).toBe(false)
  })
})

describe('Razorpay Checkout loading', () => {
  it('injects the script only on Pay, shows the script error on failure and retries', async () => {
    setMockGatewayKey('rzp_test_live1')
    const user = await loginTo('/pricing?for=broker', BROKER)
    const dlg = await openBuy(user, 'Pro')
    expect(scriptTags()).toHaveLength(0)
    await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
    const pay = await within(dlg).findByRole('button', { name: 'Pay ₹999' })
    expect(scriptTags()).toHaveLength(0)
    await user.click(pay)
    await waitFor(() => expect(scriptTags()).toHaveLength(1))
    scriptTags()[0]!.dispatchEvent(new Event('error'))
    expect(await within(dlg).findByRole('alert')).toHaveTextContent("Couldn't open the payment window. Check your connection and try again.")
    expect(scriptTags()).toHaveLength(0)
    // Retry: Checkout now available.
    payingRazorpay()
    await user.click(within(dlg).getByRole('button', { name: 'Pay ₹999' }))
    expect(await within(dlg).findByText(/^You're on Pro until/)).toBeInTheDocument()
    expect(dlg).not.toHaveTextContent(/GST/)
  })

  it('never logs payment ids or signatures', async () => {
    const spies = (['log', 'info', 'debug', 'warn', 'error'] as const).map((m) => vi.spyOn(console, m))
    setMockGatewayKey('rzp_test_live1')
    payingRazorpay()
    const user = await loginTo('/pricing?for=broker', BROKER)
    const dlg = await openBuy(user, 'Pro')
    await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
    await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹999' }))
    await within(dlg).findByText(/^You're on Pro until/)
    const logged = spies.flatMap((s) => s.mock.calls).map((c) => JSON.stringify(c.map(String)))
    expect(logged.join('\n')).not.toMatch(/pay_qa_secret|sig_qa_secret/)
  })
})

describe('checkout errors', () => {
  it('shows the rate limit copy on 429 and keeps Continue available', async () => {
    server.use(http.post('*/subscriptions/checkout', () => problem(429, 'RATE_LIMITED')))
    const user = await loginTo('/pricing?for=broker', BROKER)
    const dlg = await openBuy(user, 'Pro')
    await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
    expect(await within(dlg).findByRole('alert')).toHaveTextContent('Too many attempts. Please wait a minute and try again.')
    expect(within(dlg).getByRole('button', { name: 'Continue' })).toBeEnabled()
  })

  it('maps PAYMENT_GATEWAY_UNAVAILABLE and a PAYMENT_NOT_FOUND from simulate', async () => {
    server.use(http.post('*/subscriptions/checkout', () => problem(503, 'PAYMENT_GATEWAY_UNAVAILABLE')))
    const user = await loginTo('/pricing')
    const dlg = await openBuy(user, 'Extra listing')
    await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
    expect(await within(dlg).findByRole('alert')).toHaveTextContent('Payments are not available right now. Nothing was charged')
    server.resetHandlers()
    server.use(http.post('*/dev/payments/:id/simulate', () => problem(404, 'PAYMENT_NOT_FOUND')))
    await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
    await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹299' }))
    await user.click(within(within(dlg).getByRole('region', { name: 'Test payment (local only)' })).getByRole('button', { name: 'Pay' }))
    expect(await within(dlg).findByRole('alert')).toHaveTextContent("We couldn't find this payment. Please start again.")
  })
})

describe('featured listings', () => {
  it('tells an owner with no live listings that there is nothing to boost', async () => {
    server.use(http.get('*/me/properties', () => HttpResponse.json({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 })))
    const user = await loginTo('/pricing')
    const dlg = await openBuy(user, 'Featured boost')
    expect(await within(dlg).findByText(/You have no live listings to feature\./)).toBeInTheDocument()
    expect(within(dlg).getByRole('link', { name: 'Post property' })).toHaveAttribute('href', '/post-property')
    expect(within(dlg).getByRole('button', { name: 'Continue' })).toBeDisabled()
  })

  it.each([
    ['ALREADY_FEATURED', 'This listing is already featured.'],
    ['LISTING_NOT_ACTIVE', 'Only a live listing can be featured.'],
  ])('shows %s from the allowance call', async (code, copy) => {
    const a = properties.find((p) => p.status === 'ACTIVE' && !p.isFeatured)!
    setMockOwner(a.id!, BROKER_PHONE)
    server.use(http.post('*/me/properties/:id/feature', () => problem(409, code)))
    const user = await loginTo('/account/listings', BROKER)
    const row = (await screen.findByText(a.title!)).closest('li')!
    await user.click(await within(row).findByRole('button', { name: 'Feature (uses allowance)' }))
    expect(await within(row).findByRole('alert')).toHaveTextContent(copy)
  })
})

describe('Renew', () => {
  it('is not offered for a launch offer ending soon (only PAID plans renew)', async () => {
    setMockLaunchOffer(true, new Date(Date.now() + 2 * DAY).toISOString())
    await loginTo('/account', BROKER)
    const plan = await screen.findByRole('region', { name: 'My plan' })
    await within(plan).findByText(/^Free until/)
    expect(within(plan).queryByRole('button', { name: /Renew/ })).not.toBeInTheDocument()
  })
})

describe('sheet accessibility', () => {
  it('has a named dialog, a labelled close button and keyboard-selectable billing periods', async () => {
    const user = await loginTo('/pricing?for=broker', BROKER)
    const dlg = await openBuy(user, 'Pro')
    expect(within(dlg).getByRole('button', { name: 'Close' })).toBeInTheDocument()
    expect(within(dlg).getByRole('group', { name: 'Billing period' })).toBeInTheDocument()
    const one = within(dlg).getByRole('radio', { name: /^1 month/ })
    one.focus()
    await user.keyboard('{ArrowDown}')
    expect(within(dlg).getByRole('radio', { name: /^3 months/ })).toBeChecked()
    await user.tab()
    // Tab leaves the radio group for the footer Continue button.
    expect(within(dlg).getByRole('button', { name: 'Continue' })).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(await within(dlg).findByText('Pro · 3 months')).toBeInTheDocument()
    await user.click(within(dlg).getByRole('button', { name: 'Close' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Buy Pro' })).not.toBeInTheDocument())
  })
})
