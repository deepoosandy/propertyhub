import { Link, useLocation, useSearchParams } from 'react-router'
import { useCities } from '@/features/locations'
import type { PropertyStatus } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatHeadline, formatPrice } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, cx, EmptyState, ErrorState, Select, Skeleton } from '@/shared/ui'
import { AdminNav } from '../AdminNav'
import { MODERATION_ERRORS, useModerationQueue } from './api'
import { QUEUE_STATUSES, STATUS_LABEL } from './labels'

export function ModerationQueuePage() {
  useDocumentTitle('Listing review')
  const [params, setParams] = useSearchParams()
  const { state } = useLocation() as { state: { done?: string } | null }
  const status = (QUEUE_STATUSES.find((s) => s === params.get('status')) ?? 'PENDING_REVIEW') as PropertyStatus
  const city = params.get('city') || undefined
  const page = Math.max(0, Number(params.get('page')) || 0)
  const cities = useCities()
  const queue = useModerationQueue({ status, city, page })

  const update = (patch: Record<string, string | undefined>) => {
    const next = new URLSearchParams(params)
    for (const [k, v] of Object.entries(patch)) {
      if (v) next.set(k, v)
      else next.delete(k)
    }
    setParams(next)
  }
  const data = queue.data
  const items = data?.items ?? []

  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-5 px-4 py-6">
      <AdminNav />
      <div>
        <h1 className="text-display font-bold text-ink-900">Listing review</h1>
        <p className="text-meta text-ink-500">Oldest submitted first. Open a listing to approve, reject, suspend or reinstate it.</p>
      </div>
      {state?.done && <p role="status" className="rounded-md bg-primary-50 p-3 text-meta text-ink-900">{state.done}</p>}

      <div className="grid gap-3 sm:grid-cols-2">
        <Select label="Status" value={status} onChange={(e) => update({ status: e.target.value === 'PENDING_REVIEW' ? undefined : e.target.value, page: undefined })}>
          {QUEUE_STATUSES.map((s) => <option key={s} value={s}>{STATUS_LABEL[s]}</option>)}
        </Select>
        <Select label="City" value={city ?? ''} onChange={(e) => update({ city: e.target.value || undefined, page: undefined })}>
          <option value="">All cities</option>
          {cities.data?.map((c) => <option key={c.slug} value={c.slug}>{c.name}</option>)}
        </Select>
      </div>

      {data && <p className="text-meta text-ink-500" aria-live="polite">{data.totalItems} {data.totalItems === 1 ? 'listing' : 'listings'}</p>}

      {queue.isPending ? (
        <div className="flex flex-col gap-2" aria-busy>{[0, 1, 2].map((i) => <Skeleton key={i} className="h-24 w-full" />)}</div>
      ) : queue.isError ? (
        <ErrorState message={errorMessage(queue.error, MODERATION_ERRORS)} onRetry={() => void queue.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState
          title={status === 'PENDING_REVIEW' ? 'All caught up' : 'No listings'}
          hint={status === 'PENDING_REVIEW' ? 'No listings are waiting for review.' : 'Nothing matches these filters.'}
        />
      ) : (
        <ul className={cx('flex flex-col gap-3', queue.isPlaceholderData && 'opacity-50')}>
          {items.map((p) => (
            <li key={p.id}>
              <Link
                to={`/admin/moderation/${p.id}`}
                className="flex gap-3 rounded-lg border border-line-200 bg-white p-3 shadow-card transition hover:border-primary-500"
              >
                <div className="aspect-[4/3] w-24 shrink-0 overflow-hidden rounded-md bg-line-200 sm:w-32">
                  {p.coverImageUrl && <img src={p.coverImageUrl} alt="" loading="lazy" className="size-full object-cover" />}
                </div>
                <div className="flex min-w-0 flex-1 flex-col gap-1">
                  <p className="truncate font-semibold text-ink-900">{p.title}</p>
                  <p className="text-meta text-ink-500">
                    {p.price !== undefined && formatPrice(p.price, p.transactionType)} · {formatHeadline(p)}
                  </p>
                  <p className="truncate text-meta text-ink-500">
                    {[p.locality?.name, p.city?.name].filter(Boolean).join(', ')} · {p.posterType === 'BROKER' ? 'Broker' : 'Owner'}
                  </p>
                </div>
                <span className="self-start rounded-sm bg-line-200 px-2 py-0.5 text-caption font-semibold text-ink-700">
                  {p.status && STATUS_LABEL[p.status]}
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}

      {data && data.totalPages > 1 && (
        <nav aria-label="Pages" className="flex items-center justify-center gap-3">
          <Button variant="secondary" disabled={page === 0} onClick={() => update({ page: page > 1 ? String(page - 1) : undefined })}>← Previous</Button>
          <span className="text-meta text-ink-500">Page {page + 1} of {data.totalPages}</span>
          <Button variant="secondary" disabled={page + 1 >= data.totalPages} onClick={() => update({ page: String(page + 1) })}>Next →</Button>
        </nav>
      )}
    </div>
  )
}
