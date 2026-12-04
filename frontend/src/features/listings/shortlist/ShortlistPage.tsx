import { useState } from 'react'
import { Link, useLocation } from 'react-router'
import { loginPath, useAuth } from '@/features/auth'
import type { PropertyStatus } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, cx, EmptyState, ErrorState } from '@/shared/ui'
import { PropertyCard, PropertyCardSkeleton } from '../components/PropertyCard'
import { SHORTLIST_ERRORS, useShortlist, useToggleShortlist } from './api'

const UNAVAILABLE: Partial<Record<PropertyStatus, string>> = {
  SOLD: 'Sold',
  RENTED: 'Rented out',
  EXPIRED: 'Listing expired',
  PAUSED: 'Temporarily unavailable',
  SUSPENDED: 'No longer available',
  PENDING_REVIEW: 'Being updated',
  REJECTED: 'No longer available',
  DRAFT: 'No longer available',
}

export function ShortlistPage() {
  useDocumentTitle('Saved properties')
  const { status } = useAuth()
  const { pathname } = useLocation()
  const [page, setPage] = useState(0)
  const list = useShortlist(page)
  const remove = useToggleShortlist()

  if (status === 'loading') return <div className="h-64" aria-busy />
  if (status !== 'authenticated') {
    return (
      <EmptyState
        title="Log in to see your saved properties"
        hint="Tap the heart on any property to save it here."
        action={<Link to={loginPath(pathname)}><Button>Login</Button></Link>}
      />
    )
  }

  const data = list.data
  const items = data?.items ?? []
  return (
    <div className="mx-auto flex max-w-7xl flex-col gap-5 px-4 py-8 lg:px-6">
      <div>
        <h1 className="text-display font-bold text-ink-900">Saved properties</h1>
        {data && <p className="text-meta text-ink-500">{data.totalItems} saved</p>}
      </div>
      {remove.isError && (
        <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-danger-600">{errorMessage(remove.error, SHORTLIST_ERRORS)}</p>
      )}
      {list.isPending ? (
        <div className="grid gap-5 sm:grid-cols-2 xl:grid-cols-3">{[0, 1, 2].map((i) => <PropertyCardSkeleton key={i} />)}</div>
      ) : list.isError ? (
        <ErrorState message={errorMessage(list.error)} onRetry={() => void list.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState
          title="No saved properties yet"
          hint="Tap the heart on a property to save it and compare later."
          action={<Link to="/"><Button variant="secondary">Browse properties</Button></Link>}
        />
      ) : (
        <>
          <ul className="grid gap-5 sm:grid-cols-2 xl:grid-cols-3">
            {items.map((p) => {
              const gone = p.status && p.status !== 'ACTIVE' ? (UNAVAILABLE[p.status] ?? 'Not available') : undefined
              return (
                <li key={p.id} className="flex min-w-0 flex-col gap-2">
                  <div className={cx('relative min-w-0', gone && 'opacity-60 grayscale')}>
                    <PropertyCard property={p} showSave={false} />
                    {gone && (
                      <span className="absolute top-2 left-2 rounded-sm bg-ink-900 px-2 py-0.5 text-caption font-semibold text-white">{gone}</span>
                    )}
                  </div>
                  <Button
                    variant="ghost"
                    className="self-start"
                    disabled={remove.isPending && remove.variables?.id === p.id}
                    onClick={() =>
                      remove.mutate(
                        { id: p.id!, save: false },
                        // Removing the last item of a later page steps back a page.
                        { onSuccess: () => items.length === 1 && page > 0 && setPage((n) => n - 1) },
                      )
                    }
                    aria-label={`Remove ${p.title ?? 'property'} from saved`}
                  >
                    Remove
                  </Button>
                </li>
              )
            })}
          </ul>
          {data && data.totalPages > 1 && (
            <nav aria-label="Pages" className="flex items-center justify-center gap-3">
              <Button variant="secondary" disabled={page === 0} onClick={() => setPage((n) => n - 1)}>← Previous</Button>
              <span className="text-meta text-ink-500">Page {page + 1} of {data.totalPages}</span>
              <Button variant="secondary" disabled={page + 1 >= data.totalPages} onClick={() => setPage((n) => n + 1)}>Next →</Button>
            </nav>
          )}
        </>
      )}
    </div>
  )
}
