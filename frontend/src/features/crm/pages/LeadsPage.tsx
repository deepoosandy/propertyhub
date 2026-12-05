import { useEffect, useState, useSyncExternalStore } from 'react'
import { Link, useSearchParams } from 'react-router'
import { useAuth } from '@/features/auth'
import { useCities } from '@/features/locations'
import type { Lead, LeadSource, LeadStage } from '@/shared/api/types'
import { formatPhone } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, Chip, cx, EmptyState, Input, Select, Tabs } from '@/shared/ui'
import { useLeads, useLeadsPreview, type FollowUpDue, type LeadFilters } from '../api'
import { ContactButtons } from '../components/ContactButtons'
import { CrmError } from '../components/CrmGate'
import { FollowUpTime, LeadRow, LeadRowSkeleton } from '../components/LeadRow'
import { StageBadge } from '../components/StageBadge'
import { StageSheet } from '../components/StageSheet'
import { CRM_ERRORS, SOURCE_LABEL, STAGE_LABEL, STAGES } from '../labels'
import { errorMessage } from '@/shared/lib/errors'

const DUE_LABEL: Record<FollowUpDue, string> = { OVERDUE: 'Overdue', TODAY: 'Due today', UPCOMING: 'Upcoming' }

const desktopQuery = '(min-width: 1024px)'
function useIsDesktop() {
  return useSyncExternalStore(
    (cb) => {
      const m = window.matchMedia?.(desktopQuery)
      m?.addEventListener('change', cb)
      return () => m?.removeEventListener('change', cb)
    },
    () => !!window.matchMedia?.(desktopQuery).matches,
    () => false,
  )
}

function readFilters(sp: URLSearchParams): LeadFilters {
  const pick = <T extends string>(key: string, allowed: readonly T[]) => {
    const v = sp.get(key)
    return allowed.includes(v as T) ? (v as T) : undefined
  }
  return {
    stage: pick<LeadStage>('stage', STAGES),
    source: pick<LeadSource>('source', ['ENQUIRY', 'MANUAL', 'REFERRAL', 'WALK_IN']),
    followUpDue: pick<FollowUpDue>('due', ['OVERDUE', 'TODAY', 'UPCOMING']),
    city: sp.get('city') || undefined,
    q: sp.get('q') || undefined,
    sort: pick<NonNullable<LeadFilters['sort']>>('sort', ['NEXT_FOLLOW_UP', 'LAST_ACTIVITY', 'CREATED']),
  }
}

function BoardCard({ lead, onMove }: { lead: Lead; onMove: () => void }) {
  const name = lead.contactName || formatPhone(lead.contactPhone)
  return (
    <li className="flex flex-col gap-1 rounded-md border border-line-200 bg-white p-2">
      <Link to={`/crm/leads/${lead.id}`} className="truncate text-meta font-semibold text-ink-900 hover:text-primary-600">{name}</Link>
      <span className="text-caption text-ink-500">{formatPhone(lead.contactPhone)}</span>
      <FollowUpTime at={lead.nextFollowUpAt} className="text-caption" />
      <div className="flex items-center justify-between gap-1">
        <ContactButtons leadId={lead.id} name={lead.contactName ?? ''} phone={lead.contactPhone} compact />
        <Button variant="ghost" className="px-2 whitespace-nowrap" aria-label={`Move ${name} to another stage`} onClick={onMove}>
          Move ▾
        </Button>
      </div>
    </li>
  )
}

function BoardColumn({ stage, filters, onMove }: { stage: LeadStage; filters: LeadFilters; onMove: (l: Lead) => void }) {
  const q = useLeadsPreview({ ...filters, stage, size: 20 })
  return (
    <section aria-label={STAGE_LABEL[stage]} className="flex w-60 shrink-0 flex-col gap-2 rounded-md bg-surface-50 p-2">
      <h2 className="flex items-center justify-between text-meta font-semibold text-ink-900">
        <StageBadge stage={stage} /> <span>{q.data?.totalItems ?? ''}</span>
      </h2>
      {q.isPending ? (
        <LeadRowSkeleton />
      ) : q.isError ? (
        <CrmError error={q.error} onRetry={() => void q.refetch()} />
      ) : (
        <ul className="flex flex-col gap-2">
          {(q.data.items ?? []).map((l) => (
            <BoardCard key={l.id} lead={l} onMove={() => onMove(l)} />
          ))}
          {(q.data.totalItems ?? 0) > (q.data.items?.length ?? 0) && (
            <li>
              <Link to={`/crm/leads?stage=${stage}&view=list`} className="flex h-11 items-center text-meta font-semibold text-primary-600">
                See all {q.data.totalItems} ›
              </Link>
            </li>
          )}
        </ul>
      )}
    </section>
  )
}

export function LeadsPage() {
  useDocumentTitle('CRM · Leads')
  const [sp, setSp] = useSearchParams()
  const filters = readFilters(sp)
  const desktop = useIsDesktop()
  const board = desktop && sp.get('view') !== 'list'
  const [text, setText] = useState(filters.q ?? '')
  const [moving, setMoving] = useState<Lead | null>(null)
  const { user } = useAuth()
  const cities = useCities()
  const myCities = (cities.data ?? []).filter((c) => user?.brokerProfile?.operatingCities?.includes(c.slug ?? ''))

  const set = (key: string, value: string | undefined) => {
    const next = new URLSearchParams(sp)
    if (value) next.set(key, value)
    else next.delete(key)
    setSp(next, { replace: true })
  }

  function clearAll() {
    setText('')
    const view = sp.get('view')
    setSp(view ? { view } : {}, { replace: true })
  }

  useEffect(() => {
    const t = setTimeout(() => {
      if ((text.trim() || undefined) !== filters.q) set('q', text.trim() || undefined)
    }, 300)
    return () => clearTimeout(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [text])

  // Board mode loads one page per stage column instead.
  const list = useLeads(filters, !board)
  const leads = list.data?.pages.flatMap((p) => p.items ?? []) ?? []
  const total = list.data?.pages[0]?.totalItems
  const filtered = !!(filters.stage || filters.source || filters.city || filters.q || filters.followUpDue)

  return (
    <div className="flex flex-col gap-3 px-4 py-6">
      <div className="flex items-center justify-between gap-2">
        <h1 className="text-display font-bold text-ink-900">Leads</h1>
        {desktop && (
          <div className="flex gap-2" role="group" aria-label="View">
            <Chip selected={board} onClick={() => set('view', undefined)}>Board</Chip>
            <Chip selected={!board} onClick={() => set('view', 'list')}>List</Chip>
          </div>
        )}
      </div>
      <Input label="Search leads" placeholder="Name or phone" type="search" value={text} onChange={(e) => setText(e.target.value)} />
      {!board && (
        <Tabs
          label="Stage"
          value={filters.stage ?? 'ALL'}
          onChange={(v) => set('stage', v === 'ALL' ? undefined : v)}
          options={[{ value: 'ALL', label: 'All' }, ...STAGES.map((s) => ({ value: s, label: STAGE_LABEL[s] }))]}
        />
      )}
      <div className="grid grid-cols-3 gap-2 md:max-w-xl">
        <Select label="Follow-up" value={filters.followUpDue ?? ''} onChange={(e) => set('due', e.target.value || undefined)}>
          <option value="">Any</option>
          {Object.entries(DUE_LABEL).map(([v, l]) => (
            <option key={v} value={v}>{l}</option>
          ))}
        </Select>
        <Select label="Source" value={filters.source ?? ''} onChange={(e) => set('source', e.target.value || undefined)}>
          <option value="">Any</option>
          {Object.entries(SOURCE_LABEL).map(([v, l]) => (
            <option key={v} value={v}>{l}</option>
          ))}
        </Select>
        <Select label="City" value={filters.city ?? ''} onChange={(e) => set('city', e.target.value || undefined)}>
          <option value="">Any</option>
          {(myCities.length ? myCities : (cities.data ?? [])).map((c) => (
            <option key={c.slug} value={c.slug}>{c.name}</option>
          ))}
        </Select>
      </div>
      {filtered && (
        <Button variant="ghost" className="self-start" onClick={clearAll}>
          Clear filters
        </Button>
      )}

      {board ? (
        <div className="-mx-4 flex gap-3 overflow-x-auto px-4 pb-4">
          {STAGES.map((s) => (
            <BoardColumn key={s} stage={s} filters={{ ...filters, stage: undefined }} onMove={setMoving} />
          ))}
        </div>
      ) : list.isPending ? (
        <div className="flex flex-col gap-2" aria-busy>
          {Array.from({ length: 6 }, (_, i) => <LeadRowSkeleton key={i} />)}
        </div>
      ) : list.isError && !list.data ? (
        <CrmError error={list.error} onRetry={() => void list.refetch()} />
      ) : leads.length === 0 ? (
        filtered ? (
          <EmptyState title="No leads match" action={<Button variant="secondary" onClick={clearAll}>Clear filters</Button>} />
        ) : (
          <EmptyState
            title="No leads yet"
            hint="Enquiries on your listings appear here automatically."
            action={<Link to="/crm/leads/new" className="inline-flex h-11 items-center rounded-md bg-gradient-to-br from-primary-600 to-primary-500 px-4 text-meta font-semibold text-white">Add lead</Link>}
          />
        )
      ) : (
        <>
          <p className="text-meta text-ink-500">
            {total} {total === 1 ? 'lead' : 'leads'} · {filters.sort === 'CREATED' ? 'Newest first' : filters.sort === 'LAST_ACTIVITY' ? 'Latest activity first' : 'Sorted by next follow-up'}
          </p>
          <div className={cx('flex flex-col gap-2', list.isPlaceholderData && 'opacity-60')}>
            {leads.map((l) => (
              <LeadRow key={l.id} lead={l} />
            ))}
          </div>
          {list.isFetchNextPageError && <p role="alert" className="text-meta text-danger-600">{errorMessage(list.error, CRM_ERRORS)}</p>}
          {list.hasNextPage && (
            <Button variant="secondary" className="self-center" loading={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>
              Load more
            </Button>
          )}
        </>
      )}
      {moving && <StageSheet lead={moving} open onClose={() => setMoving(null)} />}
    </div>
  )
}
