import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { useAuth } from '@/features/auth'
import type { Checkout, Plan, Subscription } from '@/shared/api/types'
import { APP_NAME } from '@/shared/config/brand'
import { errorMessage } from '@/shared/lib/errors'
import { formatDate } from '@/shared/lib/format'
import { Button, cx, Sheet } from '@/shared/ui'
import { fetchMySubscription, subscriptionKeys } from './api'
import { formatRupees, termPricePaise } from './pricing'
import { PURCHASE_ERRORS, purchaseApi, refreshAfterPurchase, SCRIPT_ERROR, useMyActiveListings } from './purchase'
import { FAKE_GATEWAY_KEY, payWithRazorpay, type RazorpaySuccess } from './razorpay'

export type BillingMonths = 1 | 3 | 12
const PERIODS: BillingMonths[] = [1, 3, 12]
/** theme.color for Razorpay Checkout = token primary-600 (design-system.md). */
const PRIMARY_600 = '#14305a'
/** After a failed confirm the webhook still settles the payment: check /me/subscription a few times. */
export const CONFIRM_POLL_MS = 2000
const CONFIRM_POLL_TRIES = 5

/** A visible change of the effective plan (plan, end date or listing limit) after the payment. */
const planChanged = (before: Subscription | undefined, now: Subscription) =>
  !!before && (now.plan.code !== before.plan.code || now.endsAt !== before.endsAt || now.plan.maxActiveListings !== before.plan.maxActiveListings)

type Step =
  | { kind: 'configure' }
  | { kind: 'review'; checkout: Checkout }
  | { kind: 'testPay'; checkout: Checkout }
  | { kind: 'notCompleted'; checkout: Checkout }
  /** Razorpay took the payment; confirm is running or failed. The paid order is never reopened, only confirm is retried. */
  | { kind: 'confirming'; checkout: Checkout; response: RazorpaySuccess; before?: Subscription; failed: boolean }
  | { kind: 'success'; checkout: Checkout; sub: Subscription }
  | { kind: 'refundDue' }

interface Props {
  plan: Plan
  open: boolean
  onClose: () => void
  /** Featured boost target chosen elsewhere (My listings): skips the listing picker. */
  propertyId?: string
}

const discountOf = (plan: Plan, months: BillingMonths) => (months === 3 ? plan.quarterlyDiscountPct : months === 12 ? plan.yearlyDiscountPct : 0)
const monthsLabel = (m: number) => `${m} ${m === 1 ? 'month' : 'months'}`

/** Purchase sheet: configure → checkout → review → pay (Razorpay or local test gateway) → result (docs/design/screens/checkout.md). */
export function PurchaseSheet({ plan, open, onClose, propertyId: presetPropertyId }: Props) {
  const qc = useQueryClient()
  const { user } = useAuth()
  const isPlan = plan.kind === 'PLAN'
  const needsListing = plan.code === 'OWNER_FEATURED'
  const [months, setMonths] = useState<BillingMonths>(1)
  const [propertyId, setPropertyId] = useState(presetPropertyId)
  const [step, setStep] = useState<Step>({ kind: 'configure' })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const listings = useMyActiveListings(open && needsListing && !presetPropertyId)

  const close = () => {
    // Never drop a checkout, confirm or simulate in flight (Esc, ✕ and Close all come here).
    if (busy) return
    setStep({ kind: 'configure' })
    setError(undefined)
    setBusy(false)
    onClose()
  }

  const run = async (fn: () => Promise<void>) => {
    setBusy(true)
    setError(undefined)
    try {
      await fn()
    } catch (e) {
      setError(errorMessage(e, PURCHASE_ERRORS))
    } finally {
      setBusy(false)
    }
  }

  /** Paid (or simulated) result: a quoted credit that no longer applies means the payment is refunded by hand (REQ-005 r8 A). */
  const settled = async (checkout: Checkout, sub: Subscription) => {
    await refreshAfterPurchase(qc)
    // Inference, not a contract field: confirm/simulate return only the Subscription, so REFUND_DUE is read from "credit was
    // quoted but the plan did not switch" (upgrades with credit always start at once). Contract gap tracked as T-032.
    if (isPlan && checkout.creditPaise > 0 && sub.plan.code !== plan.code) setStep({ kind: 'refundDue' })
    else setStep({ kind: 'success', checkout, sub })
  }

  const startCheckout = () =>
    run(async () => {
      const checkout = await purchaseApi.checkout({
        planCode: plan.code,
        ...(isPlan ? { billingMonths: months } : {}),
        ...(needsListing ? { propertyId } : {}),
      })
      if (checkout.result === 'ACTIVATED') {
        await refreshAfterPurchase(qc)
        // Nothing was due: the plan is already on; read it back for the end date.
        const sub = await qc.fetchQuery({ queryKey: subscriptionKeys.mine(), queryFn: ({ signal }) => fetchMySubscription(signal) })
        setStep({ kind: 'success', checkout, sub })
      } else setStep({ kind: 'review', checkout })
    })

  const pay = (checkout: Checkout) => {
    if (checkout.gatewayKey === FAKE_GATEWAY_KEY) {
      setError(undefined)
      setStep({ kind: 'testPay', checkout })
      return
    }
    return run(async () => {
      // Snapshot of the plan before paying, so polling can tell when the webhook has switched the purchase on.
      const before = await qc
        .fetchQuery({ queryKey: subscriptionKeys.mine(), queryFn: ({ signal }) => fetchMySubscription(signal), staleTime: 30_000 })
        .catch(() => undefined)
      let outcome
      try {
        outcome = await payWithRazorpay({
          key: checkout.gatewayKey!,
          order_id: checkout.gatewayOrderId!,
          amount: checkout.amountPaise,
          currency: checkout.currency,
          name: APP_NAME,
          description: plan.name,
          ...(user?.phone ? { prefill: { contact: user.phone } } : {}),
          theme: { color: PRIMARY_600 },
        })
      } catch {
        setError(SCRIPT_ERROR)
        return
      }
      if (!outcome.ok) {
        setStep({ kind: 'notCompleted', checkout })
        return
      }
      const confirming = { kind: 'confirming', checkout, response: outcome.response, before, failed: false } as const
      setStep(confirming)
      await confirmPaid(confirming)
    })
  }

  /** Sends the Razorpay result to confirm (idempotent on the server); on failure keeps it for "Retry confirmation". */
  const confirmPaid = async (c: Extract<Step, { kind: 'confirming' }>) => {
    try {
      const r = c.response
      const sub = await purchaseApi.confirm(c.checkout.paymentId!, {
        razorpayPaymentId: r.razorpay_payment_id,
        razorpayOrderId: r.razorpay_order_id,
        razorpaySignature: r.razorpay_signature,
      })
      await settled(c.checkout, sub)
    } catch (e) {
      setStep({ ...c, failed: true })
      throw e
    }
  }

  // Confirm failed: the webhook settles the payment anyway, so look for the plan change for a short while.
  const pollFor = step.kind === 'confirming' && step.failed ? step : undefined
  useEffect(() => {
    if (!pollFor) return
    let tries = 0
    let stopped = false
    const timer = setInterval(() => {
      if (++tries > CONFIRM_POLL_TRIES) return clearInterval(timer)
      void fetchMySubscription()
        .then((sub) => {
          if (stopped || !planChanged(pollFor.before, sub)) return
          stopped = true
          clearInterval(timer)
          setError(undefined)
          return settled(pollFor.checkout, sub)
        })
        .catch(() => undefined)
    }, CONFIRM_POLL_MS)
    return () => {
      stopped = true
      clearInterval(timer)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- restart only when a new failed confirm starts polling
  }, [pollFor])

  const simulate = (checkout: Checkout, outcome: 'SUCCESS' | 'FAILURE') =>
    run(async () => {
      const sub = await purchaseApi.simulate(checkout.paymentId!, outcome)
      if (outcome === 'FAILURE') {
        setStep({ kind: 'notCompleted', checkout })
        return
      }
      await settled(checkout, sub)
    })

  const title =
    step.kind === 'success' ? (step.checkout.result === 'ACTIVATED' ? 'Done, nothing to pay' : 'Payment successful') : `Buy ${plan.name}`
  const finished = step.kind === 'success' || step.kind === 'refundDue'

  let footer
  if (step.kind === 'configure')
    footer = (
      <Button block loading={busy} disabled={needsListing && !propertyId} onClick={() => void startCheckout()}>
        Continue
      </Button>
    )
  else if (step.kind === 'review')
    footer = (
      <Button block loading={busy} onClick={() => void pay(step.checkout)}>
        Pay {formatRupees(step.checkout.amountPaise)}
      </Button>
    )
  else if (step.kind === 'confirming' && step.failed)
    footer = (
      <div className="flex gap-2">
        <Button variant="secondary" block disabled={busy} onClick={close}>Close</Button>
        <Button block loading={busy} onClick={() => void run(() => confirmPaid({ ...step, failed: false }))}>Retry confirmation</Button>
      </div>
    )
  else if (step.kind === 'notCompleted')
    footer = (
      <div className="flex gap-2">
        <Button variant="secondary" block disabled={busy} onClick={close}>Close</Button>
        <Button block loading={busy} onClick={() => void pay(step.checkout)}>Try again</Button>
      </div>
    )
  else if (finished) footer = <Button block onClick={close}>Done</Button>

  return (
    <Sheet open={open} title={title} onClose={close} footer={footer}>
      <div className="flex flex-col gap-4">
        {step.kind === 'configure' && (
          <Configure
            plan={plan}
            months={months}
            onMonths={setMonths}
            listingPicker={needsListing && !presetPropertyId ? { query: listings, value: propertyId, onChange: setPropertyId } : undefined}
          />
        )}
        {(step.kind === 'review' || step.kind === 'testPay') && <Review plan={plan} checkout={step.checkout} />}
        {step.kind === 'testPay' && (
          <section aria-labelledby="test-pay-title" className="flex flex-col gap-3 rounded-md border border-accent-500 bg-accent-50 p-4">
            <h3 id="test-pay-title" className="text-body font-semibold text-ink-900">Test payment (local only)</h3>
            <p className="text-meta text-ink-700">No money is taken. Choose how this test payment ends.</p>
            <div className="flex gap-2">
              <Button block loading={busy} onClick={() => void simulate(step.checkout, 'SUCCESS')}>Pay</Button>
              <Button variant="secondary" block disabled={busy} onClick={() => void simulate(step.checkout, 'FAILURE')}>Fail</Button>
            </div>
          </section>
        )}
        {step.kind === 'confirming' && (
          <p role="status" className="rounded-md bg-primary-50 p-3 text-meta text-ink-900">
            <strong>Payment received — confirming…</strong>{' '}
            {step.failed ? "We couldn't confirm it yet. Don't pay again: retry the confirmation, or check My plan in a few minutes." : 'Please keep this open.'}
          </p>
        )}
        {step.kind === 'notCompleted' && (
          <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-ink-900">
            <strong>Payment not completed.</strong> No money was taken; if it was, it comes back automatically.
          </p>
        )}
        {step.kind === 'refundDue' && (
          <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-ink-900">
            Your payment for {plan.name} couldn't be applied. We'll refund it within 7 days.
          </p>
        )}
        {step.kind === 'success' && <Success plan={plan} checkout={step.checkout} sub={step.sub} />}
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
      </div>
    </Sheet>
  )
}

interface PickerProps {
  query: ReturnType<typeof useMyActiveListings>
  value: string | undefined
  onChange: (id: string) => void
}

function Configure({ plan, months, onMonths, listingPicker }: { plan: Plan; months: BillingMonths; onMonths: (m: BillingMonths) => void; listingPicker?: PickerProps }) {
  if (plan.kind === 'PLAN')
    return (
      <>
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-2 text-body font-semibold text-ink-900">Billing period</legend>
          {PERIODS.map((m) => {
            const pct = discountOf(plan, m)
            return (
              <label
                key={m}
                className={cx(
                  'flex min-h-11 cursor-pointer items-center gap-3 rounded-md border px-3 py-2',
                  months === m ? 'border-primary-600 bg-primary-50' : 'border-line-200',
                )}
              >
                <input type="radio" name="billing" value={m} checked={months === m} onChange={() => onMonths(m)} className="size-5 accent-primary-600" />
                <span className="flex flex-1 flex-col">
                  <span className="text-body text-ink-900">{monthsLabel(m)}</span>
                  {pct > 0 && <span className="text-caption text-success-600">save {pct}%</span>}
                </span>
                <span className="text-body font-semibold text-ink-900">{formatRupees(termPricePaise(plan.pricePaise, m, pct))}</span>
              </label>
            )
          })}
        </fieldset>
        <p className="text-meta text-ink-500">No auto-renew. We remind you 3 days before it ends. You see the exact amount before paying.</p>
      </>
    )
  if (listingPicker) return <ListingPicker {...listingPicker} />
  return (
    <p className="text-body text-ink-900">
      {plan.name} · {formatRupees(plan.pricePaise)}
      <span className="block text-meta text-ink-500">Lasts {plan.durationDays} days.</span>
    </p>
  )
}

function ListingPicker({ query, value, onChange }: PickerProps) {
  if (query.isPending) return <p className="text-meta text-ink-500" aria-busy>Loading your live listings…</p>
  if (query.isError)
    return (
      <p role="alert" className="text-meta text-danger-600">
        {errorMessage(query.error)}{' '}
        <button type="button" className="min-h-11 font-semibold text-primary-600 underline" onClick={() => void query.refetch()}>Retry</button>
      </p>
    )
  const items = query.data.items ?? []
  if (items.length === 0)
    return (
      <p className="text-meta text-ink-700">
        You have no live listings to feature.{' '}
        <Link to="/post-property" className="inline-flex min-h-11 items-center font-semibold text-primary-600 underline">Post property</Link>
      </p>
    )
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-2 text-body font-semibold text-ink-900">Which listing?</legend>
      {items.map((p) => (
        <label
          key={p.id}
          className={cx('flex min-h-11 cursor-pointer items-center gap-3 rounded-md border px-3 py-2', value === p.id ? 'border-primary-600 bg-primary-50' : 'border-line-200')}
        >
          <input type="radio" name="listing" value={p.id} checked={value === p.id} onChange={() => onChange(p.id!)} className="size-5 accent-primary-600" />
          <span className="min-w-0 flex-1">
            <span className="block truncate text-body text-ink-900">{p.title}</span>
            {p.locality?.name && <span className="block text-meta text-ink-500">{p.locality.name}</span>}
          </span>
        </label>
      ))}
    </fieldset>
  )
}

function Review({ plan, checkout }: { plan: Plan; checkout: Checkout }) {
  const label = checkout.billingMonths ? `${plan.name} · ${monthsLabel(checkout.billingMonths)}` : plan.name
  return (
    <dl className="flex flex-col gap-2 text-body">
      <div className="flex justify-between gap-2">
        <dt className="text-ink-700">{label}</dt>
        <dd className="font-semibold text-ink-900">{formatRupees(checkout.amountPaise + checkout.creditPaise)}</dd>
      </div>
      {checkout.creditPaise > 0 && (
        <div className="flex justify-between gap-2 text-success-600">
          <dt>Credit for unused days</dt>
          <dd>−{formatRupees(checkout.creditPaise)}</dd>
        </div>
      )}
      <div className="flex justify-between gap-2 border-t border-line-200 pt-2">
        <dt className="font-semibold text-ink-900">To pay</dt>
        <dd className="text-price font-bold text-ink-900">{formatRupees(checkout.amountPaise)}</dd>
      </div>
      <p className="text-meta text-ink-500">Prices include all charges.</p>
    </dl>
  )
}

function Success({ plan, checkout, sub }: { plan: Plan; checkout: Checkout; sub: Subscription }) {
  const bonus = checkout.bonusDays > 0 && <p className="text-meta text-ink-700">Includes {checkout.bonusDays} bonus {checkout.bonusDays === 1 ? 'day' : 'days'} from your unused credit.</p>
  let text: string
  if (plan.code === 'OWNER_FEATURED') text = `Your listing is featured for ${plan.durationDays} days.`
  else if (plan.kind === 'ADD_ON') {
    const limit = sub.plan.maxActiveListings
    text = limit === undefined ? 'Extra listing added.' : `Extra listing added. You can now have ${limit} active ${limit === 1 ? 'listing' : 'listings'}.`
  } else if (sub.plan.code === plan.code) {
    const endsAt = sub.endsAt
    text = endsAt ? `You're on ${plan.name} until ${formatDate(endsAt)}.` : `You're on ${plan.name}.`
  } else text = `${plan.name} is paid. It starts when your current plan ends${sub.endsAt ? ` on ${formatDate(sub.endsAt)}` : ''}.`
  return (
    <div role="status" className="flex flex-col gap-1 rounded-md bg-primary-50 p-4">
      <p className="text-body font-semibold text-ink-900">{text}</p>
      {bonus}
    </div>
  )
}
