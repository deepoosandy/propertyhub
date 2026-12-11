import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, expect, it } from 'vitest'
import { properties } from '@/mocks/data'
import { setMockOwner } from '@/mocks/listings'
import { server } from '@/mocks/node'
import { mockSettlePayment } from '@/mocks/subscription'
import { mockPlan, replaceMockPlan, setMockGatewayKey, setMockLaunchOffer, setMockPaidPlan } from '@/mocks/plans'
import type { Checkout, PaymentResult, Subscription } from '@/shared/api/types'
import { APP_NAME } from '@/shared/config/brand'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'
import { RAZORPAY_SCRIPT, type RazorpayOptions } from './razorpay'

const BROKER = '9999900002'
const BROKER_PHONE = '+919999900002'
const DAY = 24 * 60 * 60 * 1000
const card = (name: string) => screen.findByRole('article', { name: new RegExp(`^${name}`) })
const sheet = (name: string) => screen.findByRole('dialog', { name })
const scriptTag = () => document.querySelector(`script[src="${RAZORPAY_SCRIPT}"]`)

afterEach(() => {
  delete window.Razorpay
  server.events.removeAllListeners('request:start')
})

/** Stand-in for Razorpay Checkout: each open() runs the next scripted outcome. */
function stubRazorpay(outcomes: Array<'pay' | 'dismiss'>) {
  const opened: RazorpayOptions[] = []
  window.Razorpay = class {
    private readonly o: RazorpayOptions
    constructor(o: RazorpayOptions) {
      this.o = o
    }
    open() {
      opened.push(this.o)
      if (outcomes.shift() === 'dismiss') this.o.modal?.ondismiss?.()
      else this.o.handler({ razorpay_payment_id: 'pay_test1', razorpay_order_id: this.o.order_id, razorpay_signature: 'sig_test1' })
    }
    on() {}
  }
  return opened
}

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

it('shows final prices without any GST wording and the Razorpay footnote', async () => {
  const user = userEvent.setup()
  renderRoute('/pricing')
  await card('Extra listing')
  expect(document.body).not.toHaveTextContent(/GST/)
  expect(screen.getByText('Prices include all charges. Pay securely with UPI, cards or netbanking via Razorpay.')).toBeInTheDocument()
  await user.click(screen.getByRole('tab', { name: 'Brokers' }))
  await card('Pro')
  expect(document.body).not.toHaveTextContent(/GST/)
})

it('sends a logged-out buyer to login and back to pricing', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/pricing?for=broker')
  await user.click(within(await card('Pro')).getByRole('button', { name: 'Buy' }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
  expect(router.state.location.search).toBe(`?next=${encodeURIComponent('/pricing?for=broker')}`)
})

it('gates buttons by audience: owners get verified first, brokers cannot buy owner add-ons', async () => {
  const user = await loginTo('/pricing?for=broker')
  expect(within(await card('Pro')).getByRole('link', { name: 'Get verified first' })).toHaveAttribute('href', '/account#broker')
  await user.click(screen.getByRole('tab', { name: 'Owners' }))
  expect(within(await card('Extra listing')).getByRole('button', { name: 'Buy' })).toBeInTheDocument()
})

it('hides owner add-on purchase from a verified broker', async () => {
  await loginTo('/pricing', BROKER)
  const extra = await card('Extra listing')
  expect(within(extra).queryByRole('button', { name: 'Buy' })).not.toBeInTheDocument()
  expect(extra).toHaveTextContent('For owner accounts')
})

it('shows billing period totals from the plan discounts', async () => {
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  expect(within(dlg).getByRole('radio', { name: /1 month/ })).toBeChecked()
  expect(within(dlg).getByRole('radio', { name: /^1 month.*₹2,499$/ })).toBeInTheDocument()
  expect(within(dlg).getByRole('radio', { name: /^3 months.*save 10%.*₹6,747$/ })).toBeInTheDocument()
  expect(within(dlg).getByRole('radio', { name: /^12 months.*save 20%.*₹23,990$/ })).toBeInTheDocument()
})

it('pays with Razorpay Checkout, confirms and shows the new plan', async () => {
  setMockGatewayKey('rzp_test_live1')
  const opened = stubRazorpay(['pay'])
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  await user.click(within(dlg).getByRole('radio', { name: /^3 months/ }))
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  expect(await within(dlg).findByText('Business · 3 months')).toBeInTheDocument()
  await user.click(within(dlg).getByRole('button', { name: 'Pay ₹6,747' }))
  expect(await within(dlg).findByText(/^You're on Business until \d{1,2} \w{3} \d{4}\.$/)).toBeInTheDocument()
  expect(opened).toHaveLength(1)
  expect(opened[0]).toMatchObject({
    key: 'rzp_test_live1',
    amount: 674700,
    currency: 'INR',
    name: APP_NAME,
    description: 'Business',
    prefill: { contact: BROKER_PHONE },
    theme: { color: '#14305a' },
  })
  expect(opened[0]!.order_id).toMatch(/^order_mock_/)
})

it('offers a retry when the Razorpay window is closed without paying', async () => {
  setMockGatewayKey('rzp_test_live1')
  stubRazorpay(['dismiss', 'pay'])
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹2,499' }))
  expect(await within(dlg).findByRole('alert')).toHaveTextContent('Payment not completed.')
  await user.click(within(dlg).getByRole('button', { name: 'Try again' }))
  expect(await within(dlg).findByText(/^You're on Business until/)).toBeInTheDocument()
})

it('switches the plan on at once when credit covers the price and shows bonus days', async () => {
  server.use(
    http.post('*/subscriptions/checkout', () => {
      setMockPaidPlan(BROKER_PHONE, 'BROKER_BUSINESS', new Date(Date.now() + 34 * DAY).toISOString())
      const body: Checkout = { result: 'ACTIVATED', planCode: 'BROKER_BUSINESS', billingMonths: 1, amountPaise: 0, creditPaise: 249900, bonusDays: 4, currency: 'INR' }
      return HttpResponse.json(body, { status: 201 })
    }),
  )
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  expect(await within(dlg).findByText(/^You're on Business until/)).toBeInTheDocument()
  expect(within(dlg).getByText('Includes 4 bonus days from your unused credit.')).toBeInTheDocument()
  expect(within(dlg).queryByRole('button', { name: /^Pay/ })).not.toBeInTheDocument()
  expect(scriptTag()).toBeNull()
})

it('tells the user a payment could not be applied when the payment is REFUND_DUE', async () => {
  const { isActive: _a, sortOrder: _s, version: _v, ...pro } = mockPlan('BROKER_PRO')!
  const unchanged: Subscription = { plan: pro, status: 'ACTIVE', source: 'LAUNCH_OFFER', usage: { activeListings: 0, openLeads: 0, featuredThisMonth: 0 } }
  server.use(
    http.post('*/subscriptions/checkout', () => {
      const body: Checkout = {
        result: 'PAYMENT_REQUIRED', planCode: 'BROKER_BUSINESS', billingMonths: 1, amountPaise: 199900, creditPaise: 50000, bonusDays: 0,
        currency: 'INR', paymentId: '01MOCKPAYREFUND', gateway: 'RAZORPAY', gatewayOrderId: 'order_x', gatewayKey: 'rzp_test_fake',
      }
      return HttpResponse.json(body, { status: 201 })
    }),
    http.post('*/dev/payments/:id/simulate', () => {
      const body: PaymentResult = { paymentId: '01MOCKPAYREFUND', paymentStatus: 'REFUND_DUE', planCode: 'BROKER_BUSINESS', subscription: unchanged }
      return HttpResponse.json(body)
    }),
  )
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  expect(await within(dlg).findByText('Credit for unused days')).toBeInTheDocument()
  expect(within(dlg).getByText('−₹500')).toBeInTheDocument()
  await user.click(within(dlg).getByRole('button', { name: 'Pay ₹1,999' }))
  await user.click(within(dlg).getByRole('button', { name: 'Pay' }))
  expect(await within(dlg).findByRole('alert')).toHaveTextContent("Your payment for Business couldn't be applied. We'll refund it within 7 days.")
})

it('uses the local test gateway without loading Razorpay (extra listing)', async () => {
  const user = await loginTo('/pricing')
  const dlg = await openBuy(user, 'Extra listing')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹299' }))
  const test = within(dlg).getByRole('region', { name: 'Test payment (local only)' })
  await user.click(within(test).getByRole('button', { name: 'Pay' }))
  expect(await within(dlg).findByText('Extra listing added. You can now have 2 active listings.')).toBeInTheDocument()
  expect(scriptTag()).toBeNull()
})

it('reports a failed test payment and lets the user retry', async () => {
  const user = await loginTo('/pricing')
  const dlg = await openBuy(user, 'Extra listing')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹299' }))
  await user.click(within(dlg).getByRole('button', { name: 'Fail' }))
  expect(await within(dlg).findByRole('alert')).toHaveTextContent('Payment not completed.')
  await user.click(within(dlg).getByRole('button', { name: 'Try again' }))
  // The same (failed, still unpaid) payment can still succeed.
  await user.click(within(within(dlg).getByRole('region', { name: 'Test payment (local only)' })).getByRole('button', { name: 'Pay' }))
  expect(await within(dlg).findByText('Extra listing added. You can now have 2 active listings.')).toBeInTheDocument()
})

it('lets an owner pick which live listing to boost', async () => {
  const listing = properties.find((p) => p.title === 'Independent house in Mahanagar colony')!
  listing.status = 'ACTIVE'
  const user = await loginTo('/pricing')
  const dlg = await openBuy(user, 'Featured boost')
  const cont = within(dlg).getByRole('button', { name: 'Continue' })
  expect(cont).toBeDisabled()
  await user.click(await within(dlg).findByRole('radio', { name: /Independent house in Mahanagar colony/ }))
  await user.click(cont)
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹199' }))
  await user.click(within(dlg).getByRole('button', { name: 'Pay' }))
  expect(await within(dlg).findByText('Your listing is featured for 15 days.')).toBeInTheDocument()
  expect(listing.isFeatured).toBe(true)
})

it('starts an owner boost from My listings and shows the featured badge', async () => {
  const listing = properties.find((p) => p.title === 'Independent house in Mahanagar colony')!
  listing.status = 'ACTIVE'
  const user = await loginTo('/account/listings')
  const row = (await screen.findByText(listing.title!)).closest('li')!
  await user.click(await within(row).findByRole('button', { name: 'Feature' }))
  const dlg = await sheet('Buy Featured boost')
  expect(within(dlg).queryByRole('radio')).not.toBeInTheDocument()
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹199' }))
  await user.click(within(dlg).getByRole('button', { name: 'Pay' }))
  await within(dlg).findByText('Your listing is featured for 15 days.')
  await user.click(within(dlg).getByRole('button', { name: 'Done' }))
  expect(await within((await screen.findByText(listing.title!)).closest('li')!).findByText(/^★ Featured until \d{1,2} \w{3}$/)).toBeInTheDocument()
})

it('features broker listings with the monthly allowance until it is used up', async () => {
  replaceMockPlan({ ...mockPlan('BROKER_PRO')!, featuredPerMonth: 1 })
  const [a, b] = properties.filter((p) => p.status === 'ACTIVE' && !p.isFeatured).slice(0, 2)
  setMockOwner(a!.id!, BROKER_PHONE)
  setMockOwner(b!.id!, BROKER_PHONE)
  const user = await loginTo('/account/listings', BROKER)
  const rowA = (await screen.findByText(a!.title!)).closest('li')!
  await user.click(await within(rowA).findByRole('button', { name: 'Feature (uses allowance)' }))
  expect(await within(rowA).findByRole('status')).toHaveTextContent(/^Featured until .+\. 1 of 1 used this month\.$/)
  const rowB = (await screen.findByText(b!.title!)).closest('li')!
  // None left: the action is disabled with the explanation (from usage.featuredThisMonth).
  await waitFor(() => expect(within(rowB).getByRole('button', { name: 'Feature (uses allowance)' })).toBeDisabled())
  const hint = within(rowB).getByText(/You've used this month's featured listings \(1\)\. Upgrade for more\./)
  expect(within(hint).getByRole('link', { name: 'See plans' })).toHaveAttribute('href', '/pricing?for=broker')
  // Brokers are never offered the paid boost.
  expect(screen.queryByRole('button', { name: 'Feature' })).not.toBeInTheDocument()
})

it('offers Renew on My plan in the last 3 days of a paid plan', async () => {
  setMockPaidPlan(BROKER_PHONE, 'BROKER_PRO', new Date(Date.now() + 2 * DAY).toISOString())
  const user = await loginTo('/account', BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText(/^Paid until/)).toBeInTheDocument()
  expect(within(plan).getByText('Paid')).toBeInTheDocument()
  await user.click(within(plan).getByRole('button', { name: 'Renew Pro' }))
  expect(await sheet('Buy Pro')).toBeInTheDocument()
})

it('does not offer Renew earlier in a paid plan', async () => {
  setMockPaidPlan(BROKER_PHONE, 'BROKER_PRO', new Date(Date.now() + 20 * DAY).toISOString())
  await loginTo('/account', BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  await within(plan).findByText(/^Paid until/)
  expect(within(plan).queryByRole('button', { name: /Renew/ })).not.toBeInTheDocument()
})

const confirmFails = () =>
  HttpResponse.json({ type: 'about:blank', title: 'Server error', status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })

async function payBusinessWithRazorpay() {
  setMockGatewayKey('rzp_test_live1')
  const opened = stubRazorpay(['pay', 'pay'])
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹2,499' }))
  return { user, dlg, opened }
}

it('retries only the confirmation when confirm fails after Razorpay took the payment', async () => {
  server.use(http.post('*/subscriptions/checkout/:id/confirm', confirmFails, { once: true }))
  const { user, dlg, opened } = await payBusinessWithRazorpay()
  expect(await within(dlg).findByText('Payment received — confirming…')).toBeInTheDocument()
  await user.click(await within(dlg).findByRole('button', { name: 'Retry confirmation' }))
  expect(await within(dlg).findByText(/^You're on Business until/)).toBeInTheDocument()
  // The paid order was never reopened.
  expect(opened).toHaveLength(1)
})

it('shows success when the webhook settles the payment after a failed confirm', async () => {
  server.use(
    http.post('*/subscriptions/checkout/:id/confirm', ({ params }) => {
      mockSettlePayment(params.id as string) // the webhook settles it meanwhile
      return confirmFails()
    }),
  )
  const { dlg, opened } = await payBusinessWithRazorpay()
  expect(await within(dlg).findByRole('button', { name: 'Retry confirmation' })).toBeInTheDocument()
  expect(within(dlg).getByText('Payment received — confirming…')).toBeInTheDocument()
  expect(await within(dlg).findByText(/^You're on Business until/, {}, { timeout: 6000 })).toBeInTheDocument()
  expect(opened).toHaveLength(1)
}, 15000)

it('cannot be closed while the confirmation is running', async () => {
  let release!: () => void
  const gate = new Promise<void>((r) => (release = r))
  server.use(
    http.post('*/subscriptions/checkout/:id/confirm', async () => {
      await gate
      return confirmFails()
    }, { once: true }),
  )
  const { user, dlg } = await payBusinessWithRazorpay()
  await within(dlg).findByText('Payment received — confirming…')
  await user.click(within(dlg).getByRole('button', { name: 'Close' }))
  await user.keyboard('{Escape}')
  expect(within(dlg).getByText('Payment received — confirming…')).toBeVisible()
  release()
  expect(await within(dlg).findByRole('button', { name: 'Retry confirmation' })).toBeInTheDocument()
})

it('keeps the renew sheet open to show success after the plan end moves', async () => {
  setMockPaidPlan(BROKER_PHONE, 'BROKER_PRO', new Date(Date.now() + 2 * DAY).toISOString())
  const user = await loginTo('/account', BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  await user.click(await within(plan).findByRole('button', { name: 'Renew Pro' }))
  const dlg = await sheet('Buy Pro')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹999' }))
  await user.click(within(within(dlg).getByRole('region', { name: 'Test payment (local only)' })).getByRole('button', { name: 'Pay' }))
  expect(await within(dlg).findByText(/^You're on Pro until/)).toBeInTheDocument()
  // endsAt left the renew window, yet the sheet stays until Done.
  await waitFor(() => expect(within(plan).queryByRole('button', { name: 'Renew Pro' })).not.toBeInTheDocument())
  expect(within(dlg).getByText(/^You're on Pro until/)).toBeVisible()
})

it('shows the featured badge and no Feature action on an owner listing already featured', async () => {
  const listing = properties.find((p) => p.title === 'Independent house in Mahanagar colony')!
  listing.status = 'ACTIVE'
  listing.isFeatured = true
  await loginTo('/account/listings')
  const row = (await screen.findByText(listing.title!)).closest('li')!
  expect(within(row).getByText('★ Featured')).toBeInTheDocument()
  await screen.findAllByRole('button', { name: 'Pause' })
  expect(within(row).queryByRole('button', { name: 'Feature' })).not.toBeInTheDocument()
})

it('shows a broker how many featurings are left before using one', async () => {
  const [a] = properties.filter((p) => p.status === 'ACTIVE' && !p.isFeatured)
  setMockOwner(a!.id!, BROKER_PHONE)
  await loginTo('/account/listings', BROKER)
  const row = (await screen.findByText(a!.title!)).closest('li')!
  const button = await within(row).findByRole('button', { name: 'Feature (uses allowance)' })
  expect(button).toBeEnabled()
  expect(button).toHaveAccessibleDescription('2 of 2 featurings left this month')
})

it('still explains FEATURED_LIMIT_REACHED when the server refuses', async () => {
  const [a] = properties.filter((p) => p.status === 'ACTIVE' && !p.isFeatured)
  setMockOwner(a!.id!, BROKER_PHONE)
  server.use(
    http.post('*/me/properties/:id/feature', () =>
      HttpResponse.json({ type: 'about:blank', title: 'Used up', status: 409, code: 'FEATURED_LIMIT_REACHED' }, { status: 409 }),
    ),
  )
  const user = await loginTo('/account/listings', BROKER)
  const row = (await screen.findByText(a!.title!)).closest('li')!
  await user.click(await within(row).findByRole('button', { name: 'Feature (uses allowance)' }))
  expect(await within(row).findByRole('alert')).toHaveTextContent("You've used this month's featured listings (2). Upgrade for more.")
})

it('shows the featured end date on a featured listing row', async () => {
  const listing = properties.find((p) => p.title === 'Independent house in Mahanagar colony')!
  Object.assign(listing, { status: 'ACTIVE', isFeatured: true, featuredUntil: '2026-12-24T10:00:00Z' })
  await loginTo('/account/listings')
  const row = (await screen.findByText(listing.title!)).closest('li')!
  expect(within(row).getByText('★ Featured until 24 Dec')).toBeInTheDocument()
})

it('detects a featured boost settled by the webhook through the payment status poll', async () => {
  const listing = properties.find((p) => p.title === 'Independent house in Mahanagar colony')!
  listing.status = 'ACTIVE'
  setMockGatewayKey('rzp_test_live1')
  const opened = stubRazorpay(['pay'])
  const polled: string[] = []
  server.use(
    http.post('*/subscriptions/checkout/:id/confirm', ({ params }) => {
      mockSettlePayment(params.id as string)
      return confirmFails()
    }),
  )
  server.events.on('request:start', ({ request }) => {
    if (request.method === 'GET' && /\/subscriptions\/payments\//.test(request.url)) polled.push(request.url)
  })
  const user = await loginTo('/account/listings')
  const row = (await screen.findByText(listing.title!)).closest('li')!
  await user.click(await within(row).findByRole('button', { name: 'Feature' }))
  const dlg = await sheet('Buy Featured boost')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹199' }))
  expect(await within(dlg).findByText('Your listing is featured for 15 days.', {}, { timeout: 6000 })).toBeInTheDocument()
  expect(polled.length).toBeGreaterThan(0)
  expect(opened).toHaveLength(1)
}, 15000)

it('keeps confirming while confirm answers PENDING and shows not completed when the payment then FAILS', async () => {
  setMockGatewayKey('rzp_test_live1')
  stubRazorpay(['pay'])
  const { isActive: _a, sortOrder: _s, version: _v, ...pro } = mockPlan('BROKER_PRO')!
  const sub: Subscription = { plan: pro, status: 'ACTIVE', source: 'LAUNCH_OFFER', usage: { activeListings: 0, openLeads: 0, featuredThisMonth: 0 } }
  const result = (paymentStatus: PaymentResult['paymentStatus']) => ({ paymentId: 'x', paymentStatus, planCode: 'BROKER_BUSINESS', subscription: sub })
  server.use(
    http.post('*/subscriptions/checkout/:id/confirm', () => HttpResponse.json(result('PENDING'))),
    http.get('*/subscriptions/payments/:id', () => HttpResponse.json(result('FAILED'))),
  )
  const user = await loginTo('/pricing?for=broker', BROKER)
  const dlg = await openBuy(user, 'Business')
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹2,499' }))
  expect(await within(dlg).findByText('Payment received — confirming…')).toBeInTheDocument()
  expect(within(dlg).getByRole('button', { name: 'Retry confirmation' })).toBeInTheDocument()
  expect(await within(dlg).findByText(/Payment not completed\./, {}, { timeout: 6000 })).toBeInTheDocument()
}, 15000)

it('offers Renew for a paid plan that ended recently', async () => {
  setMockLaunchOffer(false)
  setMockPaidPlan(BROKER_PHONE, 'BROKER_BUSINESS', new Date(Date.now() - 2 * DAY).toISOString())
  const user = await loginTo('/account', BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText(/^Your Business plan ended on \d{1,2} \w{3} \d{4}\.$/)).toBeInTheDocument()
  await user.click(await within(plan).findByRole('button', { name: 'Renew Business' }))
  const dlg = await sheet('Buy Business')
  expect(within(dlg).getByRole('radio', { name: /^12 months/ })).toBeInTheDocument()
  await user.click(within(dlg).getByRole('button', { name: 'Continue' }))
  await user.click(await within(dlg).findByRole('button', { name: 'Pay ₹2,499' }))
  await user.click(within(within(dlg).getByRole('region', { name: 'Test payment (local only)' })).getByRole('button', { name: 'Pay' }))
  expect(await within(dlg).findByText(/^You're on Business until/)).toBeInTheDocument()
})
