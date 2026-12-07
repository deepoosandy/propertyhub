import { Link } from 'react-router'
import { isPlanLimitError, limitOf } from './limits'

/** Inline copy + pricing link for a plan-limit error (docs/design/screens/plans.md); null for other errors. */
export function PlanLimitMessage({ error }: { error: unknown }) {
  if (!isPlanLimitError(error)) return null
  const limit = limitOf(error)
  const listing = error.code === 'LISTING_LIMIT_REACHED'
  const text = listing
    ? `You've reached your plan's limit of ${limit === undefined ? 'active listings' : `${limit} active ${limit === 1 ? 'listing' : 'listings'}`}.`
    : `Your plan allows ${limit === undefined ? 'only a limited number of' : limit} open leads. Close or archive some, or upgrade.`
  return (
    <>
      {text}{' '}
      <Link to={listing ? '/pricing' : '/pricing?for=broker'} className="inline-flex min-h-11 items-center font-semibold text-primary-600 underline sm:min-h-0">
        See plans
      </Link>
    </>
  )
}
