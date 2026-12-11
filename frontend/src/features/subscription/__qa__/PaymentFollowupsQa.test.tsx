// QA T-032: payments contract follow-ups not covered by Purchase.test.tsx (checkout.md, plans.md).
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, expect, it } from 'vitest'
import { server } from '@/mocks/node'
import { mockPlan, replaceMockPlan, setMockGatewayKey, setMockLaunchOffer, setMockPaidPlan } from '@/mocks/plans'
import { mockSettlePayment } from '@/mocks/subscription'
import type { PaymentResult, Subscription } from '@/shared/api/types'
import { formatDayMonth } from '@/shared/lib/format'
import { loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'
import { CONFIRM_POLL_MS } from '../PurchaseSheet'
import type { RazorpayOptions } from '../razorpay'

const BROKER = '9999900002'
const BROKER_PHONE = '+919999900002'
const DAY = 24 * 60 * 60 * 1000
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))
const card = (name: string) => screen.findByRole('article', { name: new RegExp(`^${name}`) })
const sheet = (name: string) => screen.findByRole('dialog', { name })
const isPoll = (r: Request) => r.method === 'GET' && /\/subscriptions\/payments\//.test(r.url)

afterEach(() => {
  delete window.Razorpay
  server.events.removeAllListeners()
})

function payingRazorpay() {
  window.Razorpay = class {
    private readonly o: RazorpayOptions
    constructor(o: RazorpayOptions) {
      this.o = o
    }
    open() {
      this.o.handler({ razorpay_payment_id: 'pay_qa', razorpay_order_id: this.o.order_id, razorpay_signature: 'sig_qa' })
    }
    on() {}
  }
}

async function payBusiness() {
  setMockGatewayKey('rzp_test_live1')
  payingRazorpay()
  const user = userEvent.setup()
  renderRoute(`/login?next=${encodeURIComponent('/pricing?for=broker')}`)
  await loginNamed(user, BROKER)
  await user.click(within(await card('Business')).getByRole('button', { name: 'Buy' }))
  const dlg = await sheet('Buy Business')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹2,499' }))
  return dlg
}

const confirmFails = () =>
  HttpResponse.json({ type: 'about:blank', title: 'Server error', status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })

it('formats the featured end date in IST across the UTC day boundary', () => {
  expect(formatDayMonth('2026-12-24T18:29:59Z')).toBe('24 Dec')
  expect(formatDayMonth('2026-12-24T18:30:00Z')).toBe('25 Dec')
  expect(formatDayMonth('2026-12-31T19:00:00Z')).toBe('1 Jan')
})

it('stops polling the payment once the webhook-settled result is shown', async () => {
  const polls: string[] = []
  server.events.on('request:start', ({ request }) => {
    if (isPoll(request)) polls.push(request.url)
  })
  server.use(
    http.post('*/subscriptions/checkout/:id/confirm', ({ params }) => {
      mockSettlePayment(params.id as string)
      return confirmFails()
    }),
  )
  const dlg = await payBusiness()
  expect(await within(dlg).findByText(/^You're on Business until/, {}, { timeout: 6000 })).toBeInTheDocument()
  const seen = polls.length
  expect(seen).toBe(1)
  await sleep(CONFIRM_POLL_MS * 2 + 300)
  expect(polls).toHaveLength(seen)
}, 15000)

it('gives up polling after 5 tries while the payment stays PENDING and keeps Retry confirmation', async () => {
  const { isActive: _a, sortOrder: _s, version: _v, ...pro } = mockPlan('BROKER_PRO')!
  const sub: Subscription = { plan: pro, status: 'ACTIVE', source: 'LAUNCH_OFFER', usage: { activeListings: 0, openLeads: 0, featuredThisMonth: 0 } }
  const pending: PaymentResult = { paymentId: 'x', paymentStatus: 'PENDING', planCode: 'BROKER_BUSINESS', subscription: sub }
  const polls: string[] = []
  server.events.on('request:start', ({ request }) => {
    if (isPoll(request)) polls.push(request.url)
  })
  server.use(
    http.post('*/subscriptions/checkout/:id/confirm', () => HttpResponse.json(pending)),
    http.get('*/subscriptions/payments/:id', () => HttpResponse.json(pending)),
  )
  const dlg = await payBusiness()
  expect(await within(dlg).findByText('Payment received — confirming…')).toBeInTheDocument()
  await sleep(CONFIRM_POLL_MS * 7 + 300)
  expect(polls).toHaveLength(5)
  expect(within(dlg).getByRole('button', { name: 'Retry confirmation' })).toBeInTheDocument()
  expect(within(dlg).queryByText(/^You're on Business until/)).not.toBeInTheDocument()
}, 25000)

it('does not offer Renew when the ended plan is no longer on offer', async () => {
  setMockLaunchOffer(false)
  setMockPaidPlan(BROKER_PHONE, 'BROKER_BUSINESS', new Date(Date.now() - 2 * DAY).toISOString())
  replaceMockPlan({ ...mockPlan('BROKER_BUSINESS')!, isActive: false })
  let plansLoaded = false
  server.events.on('response:mocked', ({ request }) => {
    if (request.method === 'GET' && /\/plans(\?|$)/.test(request.url)) plansLoaded = true
  })
  const user = userEvent.setup()
  renderRoute(`/login?next=${encodeURIComponent('/account')}`)
  await loginNamed(user, BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText(/^Your paid plan ended on \d{1,2} \w{3} \d{4}\.$/)).toBeInTheDocument()
  await waitFor(() => expect(plansLoaded).toBe(true))
  await sleep(100)
  expect(within(plan).queryByRole('button', { name: /^Renew/ })).not.toBeInTheDocument()
})

it('shows no Renew box once the paid plan ended more than 30 days ago', async () => {
  setMockLaunchOffer(false)
  setMockPaidPlan(BROKER_PHONE, 'BROKER_BUSINESS', new Date(Date.now() - 31 * DAY).toISOString())
  const user = userEvent.setup()
  renderRoute(`/login?next=${encodeURIComponent('/account')}`)
  await loginNamed(user, BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  await within(plan).findByText(/Starter/)
  expect(within(plan).queryByText(/plan ended on/)).not.toBeInTheDocument()
  expect(within(plan).queryByRole('button', { name: /^Renew/ })).not.toBeInTheDocument()
})
