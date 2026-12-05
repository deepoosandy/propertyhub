import { useState } from 'react'
import { useCities } from '@/features/locations'
import type { AdminUser } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatDate } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, EmptyState, ErrorState, Input, Sheet, Skeleton } from '@/shared/ui'
import { AdminNav } from '../AdminNav'
import { MODERATION_ERRORS, useBrokerDecision, useBrokerQueue } from '../moderation/api'

const REASON_MAX = 50 // contract: broker REJECT reasonCode, free text ≤ 50

export function BrokerQueuePage() {
  useDocumentTitle('Broker verification')
  const [page, setPage] = useState(0)
  const queue = useBrokerQueue(page)
  const decide = useBrokerDecision()
  const cities = useCities()
  const [rejecting, setRejecting] = useState<AdminUser>()
  const [reason, setReason] = useState('')
  const [reasonError, setReasonError] = useState<string>()
  const [done, setDone] = useState<string>()
  const cityName = (slug: string) => cities.data?.find((c) => c.slug === slug)?.name ?? slug
  const data = queue.data
  const items = data?.items ?? []

  const verify = (u: AdminUser) => {
    setDone(undefined)
    decide.mutate({ userId: u.id!, decision: { action: 'VERIFY' } }, { onSuccess: () => setDone(`Verified ${u.fullName ?? 'broker'}.`) })
  }
  const reject = () => {
    const text = reason.trim()
    if (!text) return setReasonError('Enter a reason')
    if (!rejecting) return
    const u = rejecting
    decide.mutate(
      { userId: u.id!, decision: { action: 'REJECT', reasonCode: text } },
      {
        onSuccess: () => {
          setRejecting(undefined)
          setDone(`Rejected ${u.fullName ?? 'broker'}.`)
        },
      },
    )
  }

  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-5 px-4 py-6">
      <AdminNav />
      <div>
        <h1 className="text-display font-bold text-ink-900">Broker verification</h1>
        <p className="text-meta text-ink-500">Pending broker profiles, oldest first. Brokers can post listings once verified.</p>
      </div>
      {done && <p role="status" className="rounded-md bg-primary-50 p-3 text-meta text-ink-900">{done}</p>}
      {decide.isError && !rejecting && (
        <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-danger-600">{errorMessage(decide.error, MODERATION_ERRORS)}</p>
      )}

      {queue.isPending ? (
        <div className="flex flex-col gap-2" aria-busy>{[0, 1].map((i) => <Skeleton key={i} className="h-32 w-full" />)}</div>
      ) : queue.isError ? (
        <ErrorState message={errorMessage(queue.error, MODERATION_ERRORS)} onRetry={() => void queue.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState title="All caught up" hint="No broker profiles are waiting for verification." />
      ) : (
        <ul className="flex flex-col gap-3">
          {items.map((u) => {
            const b = u.brokerProfile
            const busy = decide.isPending && decide.variables?.userId === u.id
            return (
              <li key={u.id} className="flex flex-col gap-3 rounded-lg border border-line-200 bg-white p-4 shadow-card">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div>
                    <p className="font-semibold text-ink-900">{u.fullName ?? 'No name'}</p>
                    <p className="text-meta text-ink-500">{u.phone}{u.createdAt && ` · joined ${formatDate(u.createdAt)}`}</p>
                  </div>
                  <span className="rounded-sm bg-accent-50 px-2 py-0.5 text-caption font-semibold text-accent-700">Pending</span>
                </div>
                <dl className="grid gap-x-6 gap-y-2 text-meta sm:grid-cols-2">
                  {([
                    ['Agency', b?.agencyName],
                    ['RERA number', b?.reraNumber],
                    ['Office', b?.officeAddress],
                    ['Cities', b?.operatingCities?.map(cityName).join(', ')],
                    ['Experience', b?.yearsExperience !== undefined ? `${b.yearsExperience} years` : undefined],
                  ] as Array<[string, string | undefined]>).map(([k, v]) => (
                    <div key={k}>
                      <dt className="text-caption text-ink-500">{k}</dt>
                      <dd className="text-ink-900">{v || '—'}</dd>
                    </div>
                  ))}
                </dl>
                {b?.bio && <p className="text-meta text-ink-700">{b.bio}</p>}
                <div className="flex gap-2">
                  <Button loading={busy && decide.variables?.decision.action === 'VERIFY'} disabled={busy} onClick={() => verify(u)} aria-label={`Verify ${u.fullName ?? 'broker'}`}>
                    Verify
                  </Button>
                  <Button
                    variant="secondary"
                    disabled={busy}
                    aria-label={`Reject ${u.fullName ?? 'broker'}`}
                    onClick={() => {
                      decide.reset()
                      setReason('')
                      setReasonError(undefined)
                      setRejecting(u)
                    }}
                  >
                    Reject
                  </Button>
                </div>
              </li>
            )
          })}
        </ul>
      )}

      {data && data.totalPages > 1 && (
        <nav aria-label="Pages" className="flex items-center justify-center gap-3">
          <Button variant="secondary" disabled={page === 0} onClick={() => setPage((n) => n - 1)}>← Previous</Button>
          <span className="text-meta text-ink-500">Page {page + 1} of {data.totalPages}</span>
          <Button variant="secondary" disabled={page + 1 >= data.totalPages} onClick={() => setPage((n) => n + 1)}>Next →</Button>
        </nav>
      )}

      {rejecting && (
        <Sheet
          open
          title="Reject broker profile"
          onClose={() => setRejecting(undefined)}
          footer={
            <div className="grid grid-cols-2 gap-2">
              <Button variant="secondary" onClick={() => setRejecting(undefined)}>Cancel</Button>
              <Button variant="danger" loading={decide.isPending} onClick={reject}>Reject</Button>
            </div>
          }
        >
          <form noValidate onSubmit={(e) => { e.preventDefault(); reject() }} className="flex flex-col gap-3">
            <p className="text-meta text-ink-500">The profile of {rejecting.fullName ?? 'this broker'} will be marked rejected; they can't post as a broker.</p>
            <Input
              label="Reason"
              maxLength={REASON_MAX}
              value={reason}
              error={reasonError}
              hint={`${reason.length}/${REASON_MAX}, e.g. RERA number not found`}
              onChange={(e) => {
                setReason(e.target.value)
                setReasonError(undefined)
              }}
            />
            {decide.isError && (
              <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-danger-600">{errorMessage(decide.error, MODERATION_ERRORS)}</p>
            )}
          </form>
        </Sheet>
      )}
    </div>
  )
}
