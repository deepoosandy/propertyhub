import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { useAuth } from '@/features/auth'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { cx, EmptyState, Skeleton } from '@/shared/ui'
import { useDashboard, useLeadsPreview, useSiteVisits, type LeadFilters } from '../api'
import { CrmError } from '../components/CrmGate'
import { LeadRow, LeadRowSkeleton } from '../components/LeadRow'
import { VisitRow } from '../components/VisitRow'
import { STAGE_LABEL, STAGES } from '../labels'
import { addDays, dayStart } from '../time'

function greeting(now = new Date()) {
  const h = Number(new Intl.DateTimeFormat('en-IN', { hour: 'numeric', hourCycle: 'h23', timeZone: 'Asia/Kolkata' }).format(now))
  return h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'
}

function Tile({ label, value, to, danger }: { label: string; value: number | undefined; to: string; danger?: boolean }) {
  return (
    <Link to={to} className="flex flex-col gap-1 rounded-md border border-line-200 bg-white p-3 transition hover:border-primary-500">
      <span className="text-meta text-ink-500">{label}</span>
      {value === undefined ? (
        <Skeleton className="h-7 w-10" />
      ) : (
        <span className={cx('text-display font-bold', danger && value > 0 ? 'text-danger-600' : 'text-ink-900')}>{value}</span>
      )}
    </Link>
  )
}

function Section({ title, count, more, children }: { title: string; count?: number; more?: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-2">
      <div className="flex items-center justify-between">
        <h2 className="text-title font-semibold text-ink-900">
          {title}
          {count !== undefined && ` (${count})`}
        </h2>
        {more && (
          <Link to={more} className="flex h-11 items-center text-meta font-semibold text-primary-600">
            All ›
          </Link>
        )}
      </div>
      {children}
    </section>
  )
}

function LeadSection({ title, filters, more, emptyText }: { title: string; filters: LeadFilters; more: string; emptyText: string }) {
  const q = useLeadsPreview({ ...filters, size: 3 })
  return (
    <Section title={title} count={q.data?.totalItems} more={q.data?.totalItems ? more : undefined}>
      {q.isPending ? (
        <LeadRowSkeleton />
      ) : q.isError ? (
        <CrmError error={q.error} onRetry={() => void q.refetch()} />
      ) : !q.data.items?.length ? (
        <p className="text-meta text-ink-500">{emptyText}</p>
      ) : (
        <div className="flex flex-col gap-2">
          {q.data.items!.map((l) => (
            <LeadRow key={l.id} lead={l} />
          ))}
        </div>
      )}
    </Section>
  )
}

export function DashboardPage() {
  useDocumentTitle('CRM · Today')
  const { user } = useAuth()
  const dash = useDashboard()
  const today = dayStart()
  const visits = useSiteVisits(today, addDays(today, 1))
  const d = dash.data
  const allZero = d && Object.values(d.stageCounts).every((n) => n === 0) && d.visitsThisWeek === 0

  return (
    <div className="flex flex-col gap-6 px-4 py-6">
      <h1 className="text-display font-bold text-ink-900">
        {greeting()}
        {user?.fullName ? `, ${user.fullName.split(' ')[0]}` : ''}
      </h1>

      {dash.isError ? (
        <CrmError error={dash.error} onRetry={() => void dash.refetch()} />
      ) : (
        <div className="grid grid-cols-2 gap-2 md:grid-cols-5">
          <Tile label="Overdue" value={d?.overdueFollowUps} to="/crm/leads?due=OVERDUE" danger />
          <Tile label="Due today" value={d?.followUpsDueToday} to="/crm/leads?due=TODAY" />
          <Tile label="Visits today" value={d?.visitsToday} to="/crm/visits" />
          <Tile label="New leads (7 days)" value={d?.newLeads} to="/crm/leads?sort=CREATED" />
          <Tile label="Visits this week" value={d?.visitsThisWeek} to="/crm/visits" />
        </div>
      )}

      {allZero ? (
        <EmptyState
          title="You're all caught up"
          hint="New enquiries on your listings show up here."
          action={
            <Link to="/crm/leads/new" className="inline-flex h-11 items-center rounded-md bg-gradient-to-br from-primary-600 to-primary-500 px-4 text-meta font-semibold text-white">
              Add lead
            </Link>
          }
        />
      ) : (
        <div className="grid gap-6 lg:grid-cols-2">
          <div className="flex flex-col gap-6">
            <LeadSection title="Overdue follow-ups" filters={{ followUpDue: 'OVERDUE' }} more="/crm/leads?due=OVERDUE" emptyText="Nothing overdue." />
            <LeadSection title="Today's follow-ups" filters={{ followUpDue: 'TODAY' }} more="/crm/leads?due=TODAY" emptyText="No follow-ups left today." />
          </div>
          <div className="flex flex-col gap-6">
            <Section title="Visits today">
              {visits.isPending ? (
                <LeadRowSkeleton />
              ) : visits.isError ? (
                <CrmError error={visits.error} onRetry={() => void visits.refetch()} />
              ) : visits.data.length === 0 ? (
                <p className="text-meta text-ink-500">No visits today.</p>
              ) : (
                <div className="flex flex-col gap-2">
                  {visits.data.map((v) => (
                    <VisitRow key={v.id} visit={v} />
                  ))}
                </div>
              )}
            </Section>
            <LeadSection title="Not contacted yet" filters={{ stage: 'NEW', sort: 'CREATED' }} more="/crm/leads?stage=NEW&sort=CREATED" emptyText="Every lead has been contacted." />
          </div>
        </div>
      )}

      {d && (
        <section className="flex flex-col gap-2">
          <h2 className="text-title font-semibold text-ink-900">Pipeline</h2>
          <ul className="flex flex-wrap gap-2">
            {STAGES.map((s) => (
              <li key={s}>
                <Link to={`/crm/leads?stage=${s}`} className="inline-flex h-11 items-center gap-2 rounded-full border border-line-200 bg-white px-4 text-meta text-ink-700 hover:border-primary-600">
                  {STAGE_LABEL[s]} <strong className="text-ink-900">{d.stageCounts[s]}</strong>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}
