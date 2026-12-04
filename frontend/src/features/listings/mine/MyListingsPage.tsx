import { useState } from 'react'
import { Link } from 'react-router'
import type { PropertyStatus, PropertySummary } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatHeadline, formatPrice, propertyPath } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, cx, EmptyState, ErrorState, PlusIcon, Skeleton, Tabs } from '@/shared/ui'
import { LISTING_ERRORS, useListingAction, useMyProperties, type StatusAction } from '../post/api'

type Filter = 'ALL' | PropertyStatus
const FILTERS: Array<{ value: Filter; label: string }> = [
  { value: 'ALL', label: 'All' },
  { value: 'ACTIVE', label: 'Live' },
  { value: 'PENDING_REVIEW', label: 'Under review' },
  { value: 'DRAFT', label: 'Drafts' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'PAUSED', label: 'Paused' },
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
    case 'REJECTED':
      return [{ action: 'SUBMIT', label: 'Submit for review', primary: true }, { action: 'DELETE', label: 'Delete' }]
    case 'ACTIVE':
      return [
        { action: 'PAUSE', label: 'Pause' },
        p.transactionType === 'RENT' ? { action: 'MARK_RENTED', label: 'Mark rented' } : { action: 'MARK_SOLD', label: 'Mark sold' },
      ]
    case 'PAUSED':
      return [{ action: 'RESUME', label: 'Resume', primary: true }]
    case 'EXPIRED':
      return [{ action: 'RENEW', label: 'Renew', primary: true }]
    default:
      return []
  }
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

  return (
    <div className="mx-auto flex max-w-4xl flex-col gap-5 px-4 py-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-display font-bold text-ink-900">My listings</h1>
        <Link to="/post-property">
          <Button><PlusIcon className="size-5" /> Post property</Button>
        </Link>
      </div>
      <Tabs label="Listing status" value={filter} options={FILTERS} onChange={setFilter} />

      {act.error && <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-danger-600">{errorMessage(act.error, LISTING_ERRORS)}</p>}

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
          {items.map((p) => {
            const st = p.status ? STATUS[p.status] : undefined
            const pending = act.isPending && act.variables?.id === p.id
            return (
              <li key={p.id} className="flex flex-col gap-3 rounded-lg border border-line-200 bg-white p-3 shadow-card sm:flex-row">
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
                  <div className="mt-auto flex flex-wrap gap-2 pt-2">
                    {p.status === 'ACTIVE' && (
                      <Link to={propertyPath(p)}><Button variant="ghost" className="h-9">View</Button></Link>
                    )}
                    {p.status !== 'SOLD' && p.status !== 'RENTED' && p.status !== 'SUSPENDED' && (
                      <Link to={`/post-property/${p.id}`}><Button variant="ghost" className="h-9">Edit</Button></Link>
                    )}
                    {actionsFor(p).map(({ action, label, primary }) => (
                      <Button
                        key={action}
                        variant={primary ? 'primary' : action === 'DELETE' ? 'ghost' : 'secondary'}
                        className={cx('h-9', action === 'DELETE' && 'text-danger-600 hover:bg-accent-50')}
                        disabled={pending}
                        onClick={() => {
                          const msg = CONFIRM[action]
                          if (msg && !window.confirm(msg)) return
                          act.mutate({ id: p.id!, action })
                        }}
                      >
                        {label}
                      </Button>
                    ))}
                  </div>
                </div>
              </li>
            )
          })}
        </ul>
      )}
    </div>
  )
}
