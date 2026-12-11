import { useState } from 'react'
import { Link } from 'react-router'
import { ApiError } from '@/shared/api/http'
import type { PropertySummary } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatDate } from '@/shared/lib/format'
import { Button } from '@/shared/ui'
import { useAuth } from '@/features/auth'
import { useMySubscription, usePlans } from './api'
import { isVerifiedBroker } from './audience'
import { PURCHASE_ERRORS, useFeatureWithAllowance } from './purchase'
import { PurchaseSheet } from './PurchaseSheet'

/** My listings "Feature" action for an ACTIVE listing (docs/design/screens/checkout.md): brokers use the monthly allowance, owners buy a boost. */
export function FeatureListingAction({ property }: { property: Pick<PropertySummary, 'id' | 'status' | 'isFeatured'> }) {
  const { user } = useAuth()
  if (property.status !== 'ACTIVE' || !property.id) return null
  if (isVerifiedBroker(user)) return <BrokerFeature id={property.id} featured={!!property.isFeatured} />
  return <OwnerBoost id={property.id} featured={!!property.isFeatured} />
}

function BrokerFeature({ id, featured }: { id: string; featured: boolean }) {
  const sub = useMySubscription()
  const feature = useFeatureWithAllowance()
  const allowance = sub.data?.plan.featuredPerMonth ?? 0
  if (feature.data)
    return (
      <p role="status" className="basis-full text-meta text-ink-700">
        Featured until {formatDate(feature.data.featuredUntil)}. {feature.data.usedThisMonth} of {feature.data.featuredPerMonth} used this month.
      </p>
    )
  // Brokers are never offered the paid boost; no allowance → no action.
  if (featured || allowance === 0 || !sub.data) return null
  // Display only: the server still decides (409 FEATURED_LIMIT_REACHED).
  const left = Math.max(0, allowance - sub.data.usage.featuredThisMonth)
  const limitReached = feature.error instanceof ApiError && feature.error.code === 'FEATURED_LIMIT_REACHED'
  const usedUp = (
    <>
      You've used this month's featured listings ({allowance}). Upgrade for more.{' '}
      <Link to="/pricing?for=broker" className="inline-flex min-h-11 items-center font-semibold text-primary-600 underline sm:min-h-0">See plans</Link>
    </>
  )
  const hintId = `feature-left-${id}`
  const errorId = `feature-error-${id}`
  return (
    <>
      <Button variant="secondary" className="h-11" loading={feature.isPending} disabled={left === 0} aria-describedby={feature.error ? errorId : hintId} onClick={() => feature.mutate(id)}>
        Feature (uses allowance)
      </Button>
      {!feature.error && (
        <p id={hintId} className="basis-full text-meta text-ink-500">
          {left === 0 ? usedUp : `${left} of ${allowance} ${allowance === 1 ? 'featuring' : 'featurings'} left this month`}
        </p>
      )}
      {feature.error && (
        <p id={errorId} role="alert" className="basis-full text-meta text-danger-600">
          {limitReached ? (
            usedUp
          ) : (
            errorMessage(feature.error, PURCHASE_ERRORS)
          )}
        </p>
      )}
    </>
  )
}

function OwnerBoost({ id, featured }: { id: string; featured: boolean }) {
  const [open, setOpen] = useState(false)
  const plans = usePlans('OWNER')
  const boost = plans.data?.find((p) => p.code === 'OWNER_FEATURED')
  if (!boost) return null
  return (
    <>
      {/* Already featured: the row shows the "★ Featured until …" badge instead.
          The sheet stays mounted so its Success survives the row turning featured. */}
      {!featured && <Button variant="secondary" className="h-11" onClick={() => setOpen(true)}>Feature</Button>}
      {open && <PurchaseSheet plan={boost} propertyId={id} open onClose={() => setOpen(false)} />}
    </>
  )
}
