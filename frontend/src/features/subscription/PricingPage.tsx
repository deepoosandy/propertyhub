import { useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router'
import { loginPath, useAuth } from '@/features/auth'
import type { Plan } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, EmptyState, ErrorState, Skeleton, Tabs } from '@/shared/ui'
import { usePlans, type Audience } from './api'
import { isVerifiedBroker } from './audience'
import { PurchaseSheet } from './PurchaseSheet'
import { formatRupees, planFeatures, termPrices } from './pricing'

const TABS = [
  { value: 'OWNER', label: 'Owners' },
  { value: 'BROKER', label: 'Brokers' },
] as const satisfies ReadonlyArray<{ value: Audience; label: string }>

const PANEL_ID = 'pricing-panel'
const TAB_PREFIX = 'pricing-tab'

const CTA = 'inline-flex h-11 w-full items-center justify-center rounded-md px-4 text-meta font-semibold'

function BuyCta({ plan }: { plan: Plan }) {
  const { status, user } = useAuth()
  const navigate = useNavigate()
  const { pathname, search } = useLocation()
  const [open, setOpen] = useState(false)
  if (status === 'authenticated') {
    const broker = isVerifiedBroker(user)
    if (plan.audience === 'OWNER' && broker) return <p className="text-meta text-ink-500">For owner accounts</p>
    if (plan.audience === 'BROKER' && !broker)
      return (
        <Link to="/account#broker" className={`${CTA} border border-primary-600 text-primary-600 hover:bg-primary-50`}>
          Get verified first
        </Link>
      )
  }
  return (
    <>
      <Button block onClick={() => (status === 'authenticated' ? setOpen(true) : void navigate(loginPath(pathname + search)))}>
        Buy
      </Button>
      {status === 'authenticated' && <PurchaseSheet plan={plan} open={open} onClose={() => setOpen(false)} />}
    </>
  )
}

function PlanCta({ plan }: { plan: Plan }) {
  if (plan.pricePaise > 0) return <BuyCta plan={plan} />
  return plan.audience === 'OWNER' ? (
    <Link to="/post-property" className={`${CTA} bg-gradient-to-r from-primary-600 to-primary-500 text-white`}>
      Post property free
    </Link>
  ) : (
    <Link to="/account#broker" className={`${CTA} border border-primary-600 text-primary-600 hover:bg-primary-50`}>
      Get started
    </Link>
  )
}

function PlanCard({ plan }: { plan: Plan }) {
  const free = plan.pricePaise === 0
  const unit = plan.kind === 'ADD_ON' ? ' per listing' : plan.audience === 'BROKER' && !free ? ' / month' : ''
  return (
    <article aria-labelledby={`plan-${plan.code}`} className="flex flex-col gap-4 rounded-md border border-line-200 bg-white p-5 shadow-card">
      <header className="flex flex-col gap-1">
        <h2 id={`plan-${plan.code}`} className="text-title font-semibold text-ink-900">
          {plan.name}
          {plan.kind === 'ADD_ON' && <span className="ml-2 text-caption font-medium text-ink-500">Add-on</span>}
        </h2>
        <p className="text-price font-bold text-ink-900">
          {free ? 'Free' : formatRupees(plan.pricePaise)}
          {unit && <span className="text-meta font-normal text-ink-700">{unit}</span>}
        </p>
        {termPrices(plan).map((t) => (
          <p key={t.label} className="text-meta text-ink-700">
            {formatRupees(t.paise)} / {t.label} · save {t.discountPct}%
          </p>
        ))}
      </header>
      <ul className="flex flex-1 flex-col gap-2 text-meta text-ink-700">
        {planFeatures(plan).map((f) => (
          <li key={f} className="flex gap-2">
            <span aria-hidden className="font-bold text-success-600">✓</span>
            {f}
          </li>
        ))}
      </ul>
      <PlanCta plan={plan} />
    </article>
  )
}

function PlanList({ audience }: { audience: Audience }) {
  const plans = usePlans(audience)
  if (plans.isPending)
    return (
      <div className="grid gap-4 md:grid-cols-3" aria-busy>
        {[0, 1, 2].map((i) => <Skeleton key={i} className="h-72 w-full rounded-md" />)}
      </div>
    )
  if (plans.isError) return <ErrorState message={errorMessage(plans.error)} onRetry={() => void plans.refetch()} />
  if (plans.data.length === 0) return <EmptyState title="No plans on offer right now" hint="Please check back soon." />
  return (
    <div className="grid gap-4 md:grid-cols-3">
      {plans.data.map((p) => <PlanCard key={p.code} plan={p} />)}
    </div>
  )
}

export function PricingPage() {
  useDocumentTitle('Plans & pricing')
  const [params, setParams] = useSearchParams()
  const audience: Audience = params.get('for') === 'broker' ? 'BROKER' : 'OWNER'

  return (
    <div className="mx-auto flex max-w-[1100px] flex-col gap-5 px-4 py-8 md:px-6">
      <header>
        <h1 className="text-display font-bold text-ink-900">Plans &amp; pricing</h1>
        <p className="text-meta text-ink-500">Simple prices. Owners post their first property free.</p>
      </header>
      <Tabs
        label="Plans for"
        value={audience}
        options={TABS}
        idPrefix={TAB_PREFIX}
        panelId={PANEL_ID}
        onChange={(v) => setParams(v === 'BROKER' ? { for: 'broker' } : {}, { replace: true })}
      />
      <div role="tabpanel" id={PANEL_ID} aria-labelledby={`${TAB_PREFIX}-${audience}`} className="flex flex-col gap-4">
        {audience === 'BROKER' && (
          <p className="rounded-md bg-accent-50 p-4 text-body font-semibold text-ink-900">
            <span aria-hidden>★ </span>Verified brokers get Pro free during launch
          </p>
        )}
        <PlanList audience={audience} />
      </div>
      <p className="text-meta text-ink-500">Prices include all charges. Pay securely with UPI, cards or netbanking via Razorpay.</p>
    </div>
  )
}
