import { Link } from 'react-router'
import type { Lead } from '@/shared/api/types'
import { formatDayTime, formatPhone } from '@/shared/lib/format'
import { cx, Skeleton } from '@/shared/ui'
import { SOURCE_LABEL } from '../labels'
import { requirementSummary } from '../summary'
import { useNow } from '../useNow'
import { ContactButtons } from './ContactButtons'
import { StageBadge } from './StageBadge'

export function FollowUpTime({ at, className }: { at: string | undefined; className?: string }) {
  const now = useNow()
  if (!at) return <span className={cx('text-meta text-ink-500', className)}>No follow-up</span>
  const overdue = Date.parse(at) < now
  return (
    <span className={cx('text-meta', overdue ? 'font-semibold text-danger-600' : 'text-ink-700', className)}>
      ⏰ {overdue && 'Overdue · '}
      <time dateTime={at}>{formatDayTime(at)}</time>
    </span>
  )
}

export function LeadRow({ lead }: { lead: Lead }) {
  const name = lead.contactName || formatPhone(lead.contactPhone)
  const summary = requirementSummary(lead)
  return (
    <article aria-label={name} className="relative flex flex-col gap-1 rounded-md border border-line-200 bg-white p-3 transition hover:border-primary-500">
      <div className="flex items-start justify-between gap-2">
        <Link to={`/crm/leads/${lead.id}`} className="truncate text-title font-semibold text-ink-900 after:absolute after:inset-0">
          {name}
        </Link>
        <StageBadge stage={lead.stage} />
      </div>
      <p className="text-meta text-ink-500">
        {formatPhone(lead.contactPhone)} · {SOURCE_LABEL[lead.source]}
        {lead.city?.name && ` · ${lead.city.name}`}
      </p>
      {summary && <p className="truncate text-meta text-ink-700">{summary}</p>}
      <FollowUpTime at={lead.nextFollowUpAt} />
      <ContactButtons leadId={lead.id} name={lead.contactName ?? ''} phone={lead.contactPhone} className="relative z-10 mt-1" />
    </article>
  )
}

export function LeadRowSkeleton() {
  return (
    <div className="flex flex-col gap-2 rounded-md border border-line-200 bg-white p-3" aria-hidden>
      <Skeleton className="h-5 w-40" />
      <Skeleton className="h-4 w-56" />
      <Skeleton className="h-11 w-full" />
    </div>
  )
}
