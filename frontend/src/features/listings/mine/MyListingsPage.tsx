import { useState } from 'react'
import { Link } from 'react-router'
import { FeatureListingAction, isPlanLimitError, PlanLimitMessage } from '@/features/subscription'
import type { PropertyStatus, PropertySummary } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatDate, formatDayMonth, formatHeadline, formatPrice, propertyPath } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Badge, Button, cx, EmptyState, ErrorState, PlusIcon, Skeleton, Tabs } from '@/shared/ui'
import { useProperty } from '../api'
import { LISTING_ERRORS, useListingAction, useMyProperties, type StatusAction } from '../post/api'
import { RejectionNotice } from './RejectionNotice'

type Filter = 'ALL' | PropertyStatus
const FILTERS: Array<{ value: Filter; label: string }> = [
  { value: 'ALL', label: 'All' },
  { value: 'ACTIVE', label: 'Live' },
  { value: 'PENDING_REVIEW', label: 'Under review' },
  { value: 'DRAFT', label: 'Drafts' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'PAUSED', label: 'Paused' },
  { value: 'EXPIRED', label: 'Expired' },
]

const STATUS: Record<PropertyStatus, { label: string; tone: string }> = {
  DRAFT: { label: 'Draft', tone: 'bg-line-200 text-ink-700' },
  PENDING_REVIEW: { label: 'Under review', tone: 'bg-accent-50 text-accent-700' },
  ACTIVE: { label: 'Live', tone: 'bg-success-600 text-white' },
  PAUSED: { label: 'Paused', tone: 'bg-line-200 text-ink-700' },
  REJECTED: { label: 'Rejected', tone: 'bg-danger-600 text-white' },
  SUSPENDED: { label: 'Suspended', tone: 'bg-danger-600 text-white' },
  SOLD: { label: 'Sold', tone: 'bg-primary-100 text-primary-700' },
  RENTED: { label: 'Rented', tone: 'bg-primary-100 text-primary-700' },
  EXPIRED: { label: 'Expired', tone: 'bg-line-200 text-ink-700' },
}

type Action = StatusAction | 'SUBMIT' | 'DELETE'

/** Which poster actions to offer per status (mirrors the contract's allowed transitions). */
function actionsFor(p: PropertySummary): Array<{ action: Action; label: string; primary?: boolean }> {
  switch (p.status) {
    case 'DRAFT':
      return [{ action: 'SUBMIT', label: 'Submit for review', primary: true }, { action: 'DELETE', label: 'Delete' }]
    case 'REJECTED':
      return [{ action: 'SUBMIT', label: 'Resubmit', primary: true }, { action: 'DELETE', label: 'Delete' }]
    case 'ACTIVE':
      return [
        { action: 'PAUSE', label: 'Pause' },
        p.transactionType === 'RENT' ? { action: 'MARK_RENTED', label: 'Mark rented' } : { action: 'MARK_SOLD', label: 'Mark sold' },
      ]
    case 'PAUSED':
      return [
        { action: 'RESUME', label: 'Resume', primary: true },
        p.transactionType === 'RENT' ? { action: 'MARK_RENTED', label: 'Mark rented' } : { action: 'MARK_SOLD', label: 'Mark sold' },
      ]
    case 'EXPIRED':
      return [{ action: 'RENEW', label: 'Renew', primary: true }]
    default:
      return []
  }
}

const DONE: Partial<Record<Action, string>> = {
  SUBMIT: 'Sent for review. We usually check listings within a day.',
  RENEW: 'Renewal sent for review. It goes live again once approved.',
  PAUSE: 'Listing paused. It is hidden from search until you resume it.',
  RESUME: 'Listing is live again.',
  MARK_SOLD: 'Marked as sold.',
  MARK_RENTED: 'Marked as rented.',
  DELETE: 'Listing deleted.',
}

const CONFIRM: Partial<Record<Action, string>> = {
  DELETE: 'Delete this listing? This cannot be undone.',
  MARK_SOLD: 'Mark as sold? It will stop appearing in search.',
  MARK_RENTED: 'Mark as rented? It will stop appearing in search.',
}

export function MyListingsPage() {
  useDocumentTitle('My listings')
  const [filter, setFilter] = useState<Filter>('ALL')
  const list = useMyProperties(filter === 'ALL' ? undefined : filter)
  const act = useListingAction()
  const items = list.data?.items ?? []
  const [done, setDone] = useState<string>()

  return (
    <div className="mx-auto flex max-w-4xl flex-col gap-5 px-4 py-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-display font-bold text-ink-900">My listings</h1>
        <Link to="/post-property">
          <Button><PlusIcon className="size-5" /> Post property</Button>
        </Link>
      </div>
      <Tabs label="Listing status" value={filter} options={FILTERS} onChange={setFilter} />

      {done && <p role="status" className="rounded-md bg-primary-50 p-3 text-meta text-ink-900">{done}</p>}
      {act.error && (
        <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-danger-600">
          {isPlanLimitError(act.error) ? <PlanLimitMessage error={act.error} /> : errorMessage(act.error, LISTING_ERRORS)}
        </p>
      )}

      {list.isPending ? (
        <div className="flex flex-col gap-3">{[0, 1, 2].map((i) => <Skeleton key={i} className="h-28 w-full rounded-lg" />)}</div>
      ) : list.isError ? (
        <ErrorState message={errorMessage(list.error)} onRetry={() => void list.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState
          title={filter === 'ALL' ? "You haven't posted any property yet" : 'Nothing here'}
          hint={filter === 'ALL' ? 'It is free and takes about 5 minutes.' : undefined}
          action={filter === 'ALL' && <Link to="/post-property"><Button>Post your first property</Button></Link>}
        />
      ) : (
        <ul className="flex flex-col gap-3">
          {items.map((p) => (
            <ListingRow
              key={p.id}
              p={p}
              pending={act.isPending && act.variables?.id === p.id}
              onAction={(action) => {
                const msg = CONFIRM[action]
                if (msg && !window.confirm(msg)) return
                setDone(undefined)
                act.mutate({ id: p.id!, action }, { onSuccess: () => setDone(DONE[action]) })
              }}
            />
          ))}
        </ul>
      )}
    </div>
  )
}

/** Contract/backend: only these statuses accept PUT (others → 409 LISTING_NOT_EDITABLE). */
const EDITABLE: PropertyStatus[] = ['DRAFT', 'PENDING_REVIEW', 'ACTIVE', 'PAUSED', 'REJECTED']

/** Statuses whose detail fields (rejection reason, expiry date) are worth one extra GET; see report. */
const NEEDS_DETAIL: PropertyStatus[] = ['REJECTED', 'ACTIVE', 'PAUSED', 'EXPIRED']

function ListingRow({ p, pending, onAction }: { p: PropertySummary; pending: boolean; onAction: (a: Action) => void }) {
  const st = p.status ? STATUS[p.status] : undefined
  // PropertySummary lacks rejectionReason/expiresAt, so they come from the (cached) detail.
  const detail = useProperty(p.status && NEEDS_DETAIL.includes(p.status) ? p.id : undefined).data
  const expiresAt = detail?.expiresAt
  return (
    <li className="flex flex-col gap-3 rounded-lg border border-line-200 bg-white p-3 shadow-card sm:flex-row">
      <div className="aspect-[16/10] w-full shrink-0 overflow-hidden rounded-md bg-line-200 sm:w-44">
        {p.coverImageUrl && <img src={p.coverImageUrl} alt="" className="size-full object-cover" loading="lazy" />}
      </div>
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <div className="flex items-start justify-between gap-2">
          <p className="truncate text-body font-semibold text-ink-900">{p.title}</p>
          {st && <span className={cx('shrink-0 rounded-sm px-2 py-0.5 text-caption font-semibold', st.tone)}>{st.label}</span>}
        </div>
        <p className="text-meta text-ink-500">
          {p.price !== undefined && formatPrice(p.price, p.transactionType)} · {formatHeadline(p)} · {p.locality?.name}
        </p>
        {p.isFeatured && (
          <p>
            <Badge tone="featured">★ Featured{p.featuredUntil ? ` until ${formatDayMonth(p.featuredUntil)}` : ''}</Badge>
          </p>
        )}
        {expiresAt && (p.status === 'ACTIVE' || p.status === 'PAUSED') && (
          <p className="text-meta text-ink-500">Live until {formatDate(expiresAt)}</p>
        )}
        {p.status === 'EXPIRED' && (
          <p className="text-meta text-ink-700">
            {expiresAt ? `Expired on ${formatDate(expiresAt)}. ` : ''}Renew to send it for review again.
          </p>
        )}
        {p.status === 'PENDING_REVIEW' && <p className="text-meta text-ink-500">Our team is reviewing this listing.</p>}
        {p.status === 'SUSPENDED' && <p className="text-meta text-ink-700">Hidden by our team. Contact support for details.</p>}
        {p.status === 'REJECTED' && detail && <RejectionNotice reason={detail.rejectionReason} note={detail.rejectionNote} />}
        <div className="mt-auto flex flex-wrap gap-2 pt-2">
          {p.status === 'ACTIVE' && (
            <Link to={propertyPath(p)}><Button variant="ghost" className="h-11">View</Button></Link>
          )}
          {p.status && EDITABLE.includes(p.status) && (
            <Link to={`/post-property/${p.id}`}>
              <Button variant="ghost" className="h-11">{p.status === 'REJECTED' ? 'Edit & resubmit' : 'Edit'}</Button>
            </Link>
          )}
          {actionsFor(p).map(({ action, label, primary }) => (
            <Button
              key={action}
              variant={primary ? 'primary' : action === 'DELETE' ? 'ghost' : 'secondary'}
              className={cx('h-11', action === 'DELETE' && 'text-danger-600 hover:bg-accent-50')}
              disabled={pending}
              onClick={() => onAction(action)}
            >
              {label}
            </Button>
          ))}
          <FeatureListingAction property={p} />
        </div>
      </div>
    </li>
  )
}
