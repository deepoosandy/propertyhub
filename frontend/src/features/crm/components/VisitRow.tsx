import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import type { SiteVisit } from '@/shared/api/types'
import { formatHeadline, formatPhone, formatTime } from '@/shared/lib/format'
import { Button, cx } from '@/shared/ui'
import { VISIT_STATUS_LABEL } from '../labels'
import { ContactButtons } from './ContactButtons'
import { VisitSheet, type VisitAction } from './VisitSheet'

const STATUS_STYLE: Record<SiteVisit['status'], string> = {
  SCHEDULED: 'bg-accent-50 text-accent-700',
  COMPLETED: 'bg-white border border-line-200 text-ink-900',
  CANCELLED: 'bg-line-200 text-ink-500',
  NO_SHOW: 'bg-white border border-line-200 text-danger-600',
}

export function VisitStatus({ status }: { status: SiteVisit['status'] }) {
  return (
    <span className={cx('inline-flex shrink-0 items-center gap-1 rounded-sm px-2 py-0.5 text-caption font-semibold', STATUS_STYLE[status])}>
      {status === 'COMPLETED' && <span aria-hidden className="text-success-600">✓</span>}
      {VISIT_STATUS_LABEL[status]}
    </span>
  )
}

/** One site visit: time · lead · property, with close/reschedule actions while SCHEDULED. */
export function VisitRow({ visit, showLead = true, when }: { visit: SiteVisit; showLead?: boolean; when?: string }) {
  const [action, setAction] = useState<VisitAction | null>(null)
  const [more, setMore] = useState(false)
  const menu = useRef<HTMLDivElement>(null)
  const trigger = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    if (!more) return
    const onDown = (e: MouseEvent) => !menu.current?.contains(e.target as Node) && setMore(false)
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setMore(false)
        trigger.current?.focus()
      }
    }
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [more])
  const p = visit.property
  const name = visit.leadName || (visit.leadPhone ? formatPhone(visit.leadPhone) : 'Lead')
  const act = (kind: Exclude<VisitAction['kind'], 'schedule'>) => {
    setMore(false)
    setAction({ kind, visit })
  }
  return (
    <article aria-label={`Visit ${name}`} className="flex flex-col gap-1 rounded-md border border-line-200 bg-white p-3">
      <div className="flex items-start justify-between gap-2">
        <p className="text-body font-semibold text-ink-900">
          <time dateTime={visit.scheduledAt}>{when ?? formatTime(visit.scheduledAt)}</time>
          {showLead && (
            <>
              {' · '}
              <Link to={`/crm/leads/${visit.leadId}`} className="text-primary-600 underline-offset-2 hover:underline">{name}</Link>
            </>
          )}
        </p>
        <VisitStatus status={visit.status} />
      </div>
      <p className="truncate text-meta text-ink-700">
        {p ? [formatHeadline(p), p.locality?.name].filter(Boolean).join(' · ') : 'Off-platform property'}
      </p>
      {visit.note && <p className="text-meta text-ink-500">“{visit.note}”</p>}
      {visit.outcomeNote && <p className="text-meta text-ink-500">Outcome: {visit.outcomeNote}</p>}
      {visit.feedbackRating && <p className="text-meta text-ink-500">Buyer interest: {visit.feedbackRating} of 5</p>}
      {visit.status === 'SCHEDULED' && (
        <div className="mt-1 flex flex-wrap gap-2">
          {visit.leadPhone && showLead && <ContactButtons leadId={visit.leadId} name={visit.leadName ?? ''} phone={visit.leadPhone} compact />}
          <Button variant="secondary" onClick={() => act('complete')} aria-label={`Mark visit with ${name} completed`}>Completed</Button>
          <div ref={menu} className="relative">
            <button
              ref={trigger}
              type="button"
              aria-haspopup="true"
              aria-expanded={more}
              onClick={() => setMore((m) => !m)}
              aria-label={`More actions for visit with ${name}`}
              className="inline-flex h-11 items-center rounded-md px-4 text-meta font-semibold text-primary-600 hover:bg-primary-50"
            >
              ⋯
            </button>
            {more && (
              <div
                className="absolute right-0 z-10 mt-1 flex w-44 flex-col rounded-md border border-line-200 bg-white py-1 shadow-sheet"
              >
                <button type="button" autoFocus className="h-11 px-3 text-left text-meta hover:bg-primary-50" onClick={() => act('no-show')}>No-show</button>
                <button type="button" className="h-11 px-3 text-left text-meta hover:bg-primary-50" onClick={() => act('reschedule')}>Reschedule</button>
                <button type="button" className="h-11 px-3 text-left text-meta text-danger-600 hover:bg-primary-50" onClick={() => act('cancel')}>Cancel visit</button>
              </div>
            )}
          </div>
        </div>
      )}
      <VisitSheet action={action} onClose={() => setAction(null)} />
    </article>
  )
}
