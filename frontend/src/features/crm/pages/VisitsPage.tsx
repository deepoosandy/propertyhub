import { Link, useSearchParams } from 'react-router'
import type { SiteVisit } from '@/shared/api/types'
import { istDayKey } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, cx, EmptyState, Skeleton } from '@/shared/ui'
import { useSiteVisits } from '../api'
import { CrmError } from '../components/CrmGate'
import { VisitRow } from '../components/VisitRow'
import { addDays, weekStart } from '../time'
import { useNow } from '../useNow'

const dayFmt = new Intl.DateTimeFormat('en-IN', { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'Asia/Kolkata' })
const rangeFmt = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', timeZone: 'Asia/Kolkata' })

export function VisitsPage() {
  useDocumentTitle('CRM · Site visits')
  const [sp, setSp] = useSearchParams()
  const offset = Number.parseInt(sp.get('week') ?? '0', 10) || 0
  const now = useNow()
  const from = weekStart(new Date(now), offset)
  const to = addDays(from, 7)
  const q = useSiteVisits(from, to)
  const todayKey = istDayKey(new Date(now))

  const days = Array.from({ length: 7 }, (_, i) => addDays(from, i))
  const byDay = new Map<string, SiteVisit[]>()
  for (const v of q.data ?? []) {
    const k = istDayKey(v.scheduledAt)
    byDay.set(k, [...(byDay.get(k) ?? []), v])
  }
  const label = offset === 0 ? 'This week' : offset === 1 ? 'Next week' : offset === -1 ? 'Last week' : `${rangeFmt.format(from)} – ${rangeFmt.format(addDays(to, -1))}`
  const go = (n: number) => setSp(n === 0 ? {} : { week: String(n) }, { replace: true })

  return (
    <div className="flex flex-col gap-4 px-4 py-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-display font-bold text-ink-900">Site visits</h1>
        <div className="flex items-center gap-1" role="group" aria-label="Week">
          <Button variant="ghost" aria-label="Previous week" onClick={() => go(offset - 1)}>‹</Button>
          <span className="min-w-28 text-center text-meta font-semibold text-ink-900" aria-live="polite">{label}</span>
          <Button variant="ghost" aria-label="Next week" onClick={() => go(offset + 1)}>›</Button>
        </div>
      </div>
      {q.isPending ? (
        <div className="flex flex-col gap-3" aria-busy>
          {[0, 1, 2].map((i) => <Skeleton key={i} className="h-24 w-full" />)}
        </div>
      ) : q.isError ? (
        <CrmError error={q.error} onRetry={() => void q.refetch()} />
      ) : (q.data ?? []).length === 0 ? (
        <EmptyState
          title="No visits this week"
          hint="Schedule a visit from a lead."
          action={<Link to="/crm/leads" className="inline-flex h-11 items-center font-semibold text-primary-600">Go to leads</Link>}
        />
      ) : (
        <div className={cx('flex flex-col gap-4 lg:grid lg:grid-cols-2', q.isPlaceholderData && 'opacity-60')}>
          {days.map((d) => {
            const k = istDayKey(d)
            const list = byDay.get(k) ?? []
            return (
              <section key={k} aria-label={dayFmt.format(d)} className={cx('flex flex-col gap-2', !list.length && 'hidden')}>
                <h2 className={cx('sticky top-14 z-[1] bg-surface-50 py-1 text-meta font-semibold', k === todayKey ? 'text-primary-600' : 'text-ink-900')}>
                  {k === todayKey ? `Today, ${dayFmt.format(d)}` : dayFmt.format(d)}
                </h2>
                {list.map((v) => <VisitRow key={v.id} visit={v} />)}
              </section>
            )
          })}
        </div>
      )}
    </div>
  )
}
