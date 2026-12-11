import { useState } from 'react'
import { Link } from 'react-router'
import type { Plan, Subscription } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatDate } from '@/shared/lib/format'
import { ArrowRightIcon, Badge, Button, cx, Skeleton } from '@/shared/ui'
import { useMySubscription, usePlans } from './api'
import { PurchaseSheet } from './PurchaseSheet'

const SOURCE_LABEL: Record<Subscription['source'], string> = { FREE: 'Free', LAUNCH_OFFER: 'Launch offer', PAID: 'Paid' }
/** Renew is offered in the last 3 days, matching the reminder 3 days before the end (REQ-005 r7). */
const RENEW_WINDOW_MS = 3 * 24 * 60 * 60 * 1000
const canRenew = (s: Subscription) => s.source === 'PAID' && !!s.endsAt && new Date(s.endsAt).getTime() - Date.now() <= RENEW_WINDOW_MS

/** A paid plan that ended recently (Subscription.lastPaid): offer Renew with the period picker. */
function LastPaid({ sub, lastPaid, onRenew }: { sub: Subscription; lastPaid: NonNullable<Subscription['lastPaid']>; onRenew: (p: Plan) => void }) {
  const plans = usePlans(sub.plan.audience)
  const plan = plans.data?.find((p) => p.code === lastPaid.planCode)
  return (
    <div className="flex flex-col gap-2 rounded-md bg-accent-50 p-3">
      <p className="text-meta text-ink-900">
        Your {plan ? `${plan.name} plan` : 'paid plan'} ended on {formatDate(lastPaid.endedAt)}.
      </p>
      {/* An inactive plan is not on offer any more (no Renew); the pricing link below still works. */}
      {plan && plan.pricePaise > 0 && (
        <Button className="self-start" onClick={() => onRenew(plan)}>Renew {plan.name}</Button>
      )}
    </div>
  )
}

function UsageRow({ label, used, limit }: { label: string; used: number; limit: number | undefined }) {
  const full = limit !== undefined && used >= limit
  return (
    <div className="flex flex-col gap-1">
      <p className="flex justify-between text-meta text-ink-700">
        <span>{label}</span>
        <span className={cx('font-semibold', full ? 'text-danger-600' : 'text-ink-900')}>
          {limit === undefined ? `${used} · Unlimited` : `${used} / ${limit}`}
        </span>
      </p>
      {limit !== undefined && (
        <div
          role="progressbar"
          aria-label={label}
          aria-valuemin={0}
          aria-valuemax={limit}
          aria-valuenow={Math.min(used, limit)}
          aria-valuetext={`${used} of ${limit}`}
          className="h-2 overflow-hidden rounded-full bg-line-200"
        >
          {/* Dynamic width is the one allowed inline style. */}
          <div className={cx('h-full rounded-full', full ? 'bg-danger-600' : 'bg-primary-600')} style={{ width: `${limit === 0 ? 100 : Math.min(100, (used / limit) * 100)}%` }} />
        </div>
      )}
    </div>
  )
}

/** Account page "My plan" card: effective plan, source and usage (docs/design/screens/plans.md). */
export function MyPlanCard() {
  const sub = useMySubscription()
  // The plan being renewed is kept so the sheet (and its Success) stays open after endsAt moves out of the renew window.
  const [renewing, setRenewing] = useState<Plan>()
  return (
    <section aria-labelledby="my-plan-title" className="flex flex-col gap-3 rounded-lg border border-line-200 bg-white p-5">
      <div className="flex items-center justify-between gap-2">
        <h2 id="my-plan-title" className="text-title font-semibold text-ink-900">My plan</h2>
        {sub.data && <Badge tone={sub.data.source === 'FREE' ? 'neutral' : 'featured'}>{SOURCE_LABEL[sub.data.source]}</Badge>}
      </div>
      {sub.isPending ? (
        <Skeleton className="h-24 w-full" />
      ) : sub.isError ? (
        <p role="alert" className="text-meta text-danger-600">
          {errorMessage(sub.error)}{' '}
          <button type="button" className="min-h-11 font-semibold text-primary-600 underline" onClick={() => void sub.refetch()}>Retry</button>
        </p>
      ) : (
        <>
          <div>
            <p className="text-body font-semibold text-ink-900">{sub.data.plan.name}</p>
            {sub.data.endsAt && <p className="text-meta text-ink-500">{sub.data.source === 'PAID' ? 'Paid until' : 'Free until'} {formatDate(sub.data.endsAt)}</p>}
          </div>
          <UsageRow label="Active listings" used={sub.data.usage.activeListings} limit={sub.data.plan.maxActiveListings} />
          {sub.data.plan.crmEnabled && <UsageRow label="Open leads" used={sub.data.usage.openLeads} limit={sub.data.plan.maxOpenLeads} />}
          {canRenew(sub.data) && (
            <Button className="self-start" onClick={() => setRenewing(sub.data.plan)}>Renew {sub.data.plan.name}</Button>
          )}
          {sub.data.source !== 'PAID' && sub.data.lastPaid && <LastPaid sub={sub.data} lastPaid={sub.data.lastPaid} onRenew={setRenewing} />}
        </>
      )}
      {renewing && <PurchaseSheet plan={renewing} open onClose={() => setRenewing(undefined)} />}
      <Link to={sub.data?.plan.audience === 'BROKER' ? '/pricing?for=broker' : '/pricing'} className="group inline-flex min-h-11 items-center gap-1 self-start text-meta font-semibold text-primary-600">
        See plans and prices <ArrowRightIcon className="size-4 transition group-hover:translate-x-0.5" />
      </Link>
    </section>
  )
}
