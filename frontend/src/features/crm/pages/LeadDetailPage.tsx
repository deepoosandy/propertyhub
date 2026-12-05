import { useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError } from '@/shared/api/http'
import type { FollowUp, LeadActivity, LeadDetail } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatAgo, formatDayTime, formatHeadline, formatPhone, formatPrice, propertyPath } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, EmptyState, Select, Sheet, Skeleton, Textarea, useToast } from '@/shared/ui'
import { useArchiveLead, useLead, useLogActivity, useOlderActivities, useUpdateLead } from '../api'
import { AddPropertySheet } from '../components/AddPropertySheet'
import { AfterContactSheet } from '../components/AfterContactSheet'
import { ContactButtons } from '../components/ContactButtons'
import { CrmError } from '../components/CrmGate'
import { FollowUpSheet, type FollowUpAction } from '../components/FollowUpSheet'
import { crmErrorText, useMutationErrorText } from '../useMutationErrorText'
import { useNow } from '../useNow'
import { requirementSummary } from '../summary'
import { StageBadge } from '../components/StageBadge'
import { StageSheet } from '../components/StageSheet'
import { VisitRow } from '../components/VisitRow'
import { VisitSheet, type VisitAction } from '../components/VisitSheet'
import { FOLLOW_UP_STATUS_LABEL, lostReasonLabel, SOURCE_LABEL, STAGE_LABEL } from '../labels'

function activityText(a: LeadActivity): string {
  switch (a.type) {
    case 'STAGE_CHANGE':
      return `Stage → ${a.toStage ? STAGE_LABEL[a.toStage] : '?'}${a.lostReason ? ` (${lostReasonLabel(a.lostReason)})` : ''}`
    case 'CALL':
      return 'Called'
    case 'WHATSAPP':
      return 'WhatsApp message'
    case 'SMS':
      return 'SMS'
    case 'EMAIL':
      return 'Email'
    case 'VISIT':
      // The payload doesn't say whether the visit was scheduled, rescheduled or closed: neutral label.
      return 'Site visit'
    case 'FOLLOW_UP':
      // Same for follow-ups (added, done, rescheduled, cancelled).
      return 'Follow-up'
    default:
      return a.enquiryId ? 'Enquiry' : 'Note'
  }
}

function Timeline({ lead }: { lead: LeadDetail }) {
  const [older, setOlder] = useState(false)
  const recent = lead.activities ?? []
  const more = useOlderActivities(lead.id, older)
  const items = [...recent, ...(more.data?.pages.flatMap((p) => p.items ?? []) ?? [])]
  if (!items.length) return <p className="text-meta text-ink-500">No activity yet. Call or add a note.</p>
  const canLoad = older ? more.hasNextPage : recent.length >= 20
  return (
    <>
      <ol className="flex flex-col gap-3 border-l-2 border-line-200 pl-4">
        {items.map((a) => (
          <li key={a.id} className="relative">
            <span aria-hidden className="absolute top-1.5 -left-[1.4rem] size-2.5 rounded-full bg-primary-600" />
            <p className="text-meta text-ink-500">
              <time dateTime={a.createdAt}>{formatDayTime(a.createdAt)}</time> · <span className="font-semibold text-ink-900">{activityText(a)}</span>
            </p>
            {a.body && <p className="text-body whitespace-pre-line text-ink-700">{a.enquiryId ? `“${a.body}”` : a.body}</p>}
          </li>
        ))}
      </ol>
      {more.isError && <p role="alert" className="text-meta text-danger-600">{errorMessage(more.error)}</p>}
      {canLoad && (
        <Button variant="ghost" className="self-start" loading={more.isFetching} onClick={() => (older ? void more.fetchNextPage() : setOlder(true))}>
          Show older
        </Button>
      )}
    </>
  )
}

function NoteSheet({ leadId, open, onClose }: { leadId: string; open: boolean; onClose: () => void }) {
  const [type, setType] = useState<'NOTE' | 'CALL' | 'WHATSAPP' | 'SMS' | 'EMAIL'>('NOTE')
  const [body, setBody] = useState('')
  const [error, setError] = useState<string>()
  const log = useLogActivity()
  const toast = useToast()
  const errorText = useMutationErrorText()
  function close() {
    setBody('')
    setType('NOTE')
    setError(undefined)
    onClose()
  }
  return (
    <Sheet open={open} onClose={close} title="Add to timeline">
      <form
        noValidate
        className="flex flex-col gap-4"
        onSubmit={async (e) => {
          e.preventDefault()
          if (type === 'NOTE' && !body.trim()) return setError('Write a note first.')
          try {
            await log.mutateAsync({ leadId, type, body: body.trim() || undefined })
            toast.show('Added to the timeline.')
            close()
          } catch (err) {
            setError(errorText(err))
          }
        }}
      >
        <Select label="Type" value={type} onChange={(e) => setType(e.target.value as typeof type)}>
          <option value="NOTE">Note</option>
          <option value="CALL">Call (made outside the app)</option>
          <option value="WHATSAPP">WhatsApp</option>
          <option value="SMS">SMS</option>
          <option value="EMAIL">Email</option>
        </Select>
        <Textarea label={type === 'NOTE' ? 'Note' : 'Details (optional)'} maxLength={2000} value={body} onChange={(e) => setBody(e.target.value)} hint={`${body.length}/2000`} />
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
        <Button type="submit" size="lg" block loading={log.isPending}>Save</Button>
      </form>
    </Sheet>
  )
}

function NextFollowUp({ lead, onAction }: { lead: LeadDetail; onAction: (a: FollowUpAction) => void }) {
  const now = useNow()
  const pending = (lead.followUps ?? []).filter((f) => f.status === 'PENDING').sort((a, b) => a.dueAt.localeCompare(b.dueAt))
  const next: FollowUp | undefined = pending[0]
  const recent = (lead.followUps ?? []).filter((f) => f.status !== 'PENDING').slice(0, 3)
  return (
    <section aria-labelledby="fu-title" className="flex flex-col gap-2 rounded-md border border-line-200 bg-white p-4">
      <h2 id="fu-title" className="text-title font-semibold text-ink-900">Next follow-up</h2>
      {next ? (
        <>
          <p className={Date.parse(next.dueAt) < now ? 'font-semibold text-danger-600' : 'text-ink-900'}>
            ⏰ {Date.parse(next.dueAt) < now && 'Overdue · '}
            <time dateTime={next.dueAt}>{formatDayTime(next.dueAt)}</time>
          </p>
          {next.note && <p className="text-meta text-ink-700">“{next.note}”</p>}
          <div className="flex flex-wrap gap-2">
            <Button onClick={() => onAction({ kind: 'done', followUp: next })}>✓ Done</Button>
            <Button variant="secondary" onClick={() => onAction({ kind: 'reschedule', followUp: next })}>Reschedule</Button>
            <Button variant="ghost" aria-label="Cancel follow-up" onClick={() => onAction({ kind: 'cancel', followUp: next })}>✕ Cancel</Button>
          </div>
          {pending.length > 1 && <p className="text-meta text-ink-500">+{pending.length - 1} more scheduled</p>}
        </>
      ) : (
        <Button variant="secondary" className="self-start" onClick={() => onAction({ kind: 'create', leadId: lead.id })}>+ Schedule follow-up</Button>
      )}
      {recent.length > 0 && (
        <ul className="mt-1 flex flex-col gap-1 border-t border-line-200 pt-2">
          {recent.map((f) => (
            <li key={f.id} className="text-meta text-ink-500">
              <span className={f.status === 'CANCELLED' ? 'line-through' : undefined}>{formatDayTime(f.dueAt)}</span> ·{' '}
              <span className={f.status === 'MISSED' ? 'text-danger-600' : undefined}>{FOLLOW_UP_STATUS_LABEL[f.status]}</span>
              {f.outcomeNote && ` · ${f.outcomeNote}`}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export function LeadDetailPage() {
  const { id } = useParams()
  const q = useLead(id)
  const lead = q.data
  useDocumentTitle(lead ? `${lead.contactName || formatPhone(lead.contactPhone)} · CRM` : 'Lead · CRM')
  const [stageOpen, setStageOpen] = useState(false)
  const [moreOpen, setMoreOpen] = useState(false)
  const [confirmArchive, setConfirmArchive] = useState(false)
  const [noteOpen, setNoteOpen] = useState(false)
  const [addProperty, setAddProperty] = useState(false)
  const [followUp, setFollowUp] = useState<FollowUpAction | null>(null)
  const [visit, setVisit] = useState<VisitAction | null>(null)
  const [after, setAfter] = useState<'CALL' | 'WHATSAPP' | null>(null)
  const pendingContact = useRef<'CALL' | 'WHATSAPP' | null>(null)
  const update = useUpdateLead()
  const archive = useArchiveLead()
  const toast = useToast()
  const [actionError, setActionError] = useState<{ text: string; leadId?: string }>()

  // "How did it go?" opens when the user comes back from the dialer / WhatsApp (or shortly after, if the tab never hid).
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === 'visible' && pendingContact.current) {
        setAfter(pendingContact.current)
        pendingContact.current = null
      }
    }
    document.addEventListener('visibilitychange', onVisible)
    return () => document.removeEventListener('visibilitychange', onVisible)
  }, [])
  function onContact(kind: 'CALL' | 'WHATSAPP') {
    pendingContact.current = kind
    setTimeout(() => {
      if (pendingContact.current && document.visibilityState === 'visible') {
        setAfter(pendingContact.current)
        pendingContact.current = null
      }
    }, 1500)
  }

  if (q.isPending) {
    return (
      <div className="flex flex-col gap-3 px-4 py-6" aria-busy>
        <Skeleton className="h-8 w-56" />
        <Skeleton className="h-5 w-40" />
        <Skeleton className="h-28 w-full" />
        <Skeleton className="h-40 w-full" />
      </div>
    )
  }
  if (q.isError) {
    if (q.error instanceof ApiError && q.error.status === 404) {
      return (
        <EmptyState
          title="This lead no longer exists."
          action={<Link to="/crm/leads" className="inline-flex h-11 items-center font-semibold text-primary-600">Back to leads</Link>}
        />
      )
    }
    return <CrmError error={q.error} onRetry={() => void q.refetch()} />
  }
  const l = q.data
  const name = l.contactName || formatPhone(l.contactPhone)
  const interested = l.interestedProperties ?? []

  async function removeProperty(pid: string) {
    setActionError(undefined)
    try {
      await update.mutateAsync({ id: l.id, version: l.version, interestedPropertyIds: interested.map((p) => p.id ?? '').filter((x) => x && x !== pid) })
      toast.show('Property removed.')
    } catch (e) {
      const text = crmErrorText(e)
      if (text) setActionError({ text })
    }
  }

  async function setArchived(archived: boolean) {
    setMoreOpen(false)
    setConfirmArchive(false)
    setActionError(undefined)
    try {
      await archive.mutateAsync({ id: l.id, archived })
      toast.show(archived ? 'Lead archived.' : 'Lead restored.')
    } catch (e) {
      const dup = e instanceof ApiError && e.code === 'LEAD_DUPLICATE' ? e.member('leadId') : undefined
      const text = crmErrorText(e)
      if (text) setActionError({ text, leadId: dup })
    }
  }

  const contact = (
    <ContactButtons leadId={l.id} name={l.contactName ?? ''} phone={l.contactPhone} onContact={onContact} />
  )

  return (
    <div className="flex flex-col gap-4 px-4 py-6">
      <Link to="/crm/leads" className="flex h-11 items-center self-start text-meta font-semibold text-primary-600">← Leads</Link>
      {l.archived && (
        <div role="status" className="flex flex-wrap items-center justify-between gap-2 rounded-md bg-line-200 p-3 text-meta text-ink-900">
          This lead is archived.
          <Button variant="secondary" loading={archive.isPending} onClick={() => void setArchived(false)}>Restore</Button>
        </div>
      )}
      {actionError && (
        <p role="alert" className="text-meta text-danger-600">
          {actionError.text}{' '}
          {actionError.leadId && <Link to={`/crm/leads/${actionError.leadId}`} className="font-semibold underline">Open existing lead</Link>}
        </p>
      )}

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[360px_minmax(0,1fr)]">
        <div className="flex flex-col gap-4">
          <header className="flex flex-col gap-2">
            <h1 className="text-display font-bold text-ink-900">{name}</h1>
            <p className="flex items-center gap-2 text-body text-ink-700">
              {formatPhone(l.contactPhone)}
              <button
                type="button"
                className="h-11 px-2 text-meta text-primary-600"
                onClick={() => void navigator.clipboard?.writeText(l.contactPhone).then(() => toast.show('Number copied.'), () => undefined)}
              >
                Copy
              </button>
            </p>
            {l.contactEmail && <p className="text-meta text-ink-700">{l.contactEmail}</p>}
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                aria-label={`Stage: ${STAGE_LABEL[l.stage]}. Change stage`}
                disabled={l.archived}
                onClick={() => setStageOpen(true)}
                className="flex h-11 items-center gap-1 rounded-md border border-line-200 px-2 disabled:opacity-60"
              >
                <StageBadge stage={l.stage} /> <span aria-hidden>▾</span>
              </button>
              <span className="text-meta text-ink-500">
                {SOURCE_LABEL[l.source]} · {formatAgo(l.createdAt)}
                {l.city?.name && ` · ${l.city.name}`}
              </span>
            </div>
            {l.stage === 'LOST' && l.lostReason && (
              <p className="text-meta text-danger-600">Lost: {lostReasonLabel(l.lostReason)}{l.lostNote && ` · ${l.lostNote}`}</p>
            )}
            <div className="hidden gap-2 lg:flex">
              <div className="flex-1">{contact}</div>
              <Button variant="ghost" aria-label="More actions" onClick={() => setMoreOpen(true)}>⋯</Button>
            </div>
          </header>

          {!l.archived && <NextFollowUp lead={l} onAction={setFollowUp} />}

          <section aria-labelledby="req-title" className="flex flex-col gap-1 rounded-md border border-line-200 bg-white p-4">
            <div className="flex items-center justify-between">
              <h2 id="req-title" className="text-title font-semibold text-ink-900">Requirement</h2>
              {!l.archived && <Link to={`/crm/leads/${l.id}/edit`} className="flex h-11 items-center text-meta font-semibold text-primary-600">Edit ›</Link>}
            </div>
            <p className="text-body text-ink-700">
              {requirementSummary({ requirement: l.requirement }) || "Add what they're looking for."}
            </p>
            {l.notes && <p className="whitespace-pre-line text-meta text-ink-500">{l.notes}</p>}
          </section>

          <section aria-labelledby="ip-title" className="flex flex-col gap-2 rounded-md border border-line-200 bg-white p-4">
            <div className="flex items-center justify-between">
              <h2 id="ip-title" className="text-title font-semibold text-ink-900">Interested properties</h2>
              {!l.archived && <Button variant="ghost" onClick={() => setAddProperty(true)}>+ Add</Button>}
            </div>
            {interested.length === 0 ? (
              <p className="text-meta text-ink-500">No properties yet.</p>
            ) : (
              <ul className="flex flex-col gap-2">
                {interested.map((p) => {
                  const enquired = (l.enquiries ?? []).find((e) => e.property?.id === p.id)
                  return (
                    <li key={p.id} className="flex items-center gap-3">
                      {p.coverImageUrl ? (
                        <img src={p.coverImageUrl} alt="" loading="lazy" className="size-16 shrink-0 rounded-sm object-cover" />
                      ) : (
                        <span className="size-16 shrink-0 rounded-sm bg-line-200" aria-hidden />
                      )}
                      <span className="min-w-0 flex-1">
                        <Link to={propertyPath(p)} className="block truncate text-meta font-semibold text-ink-900 hover:text-primary-600">
                          {p.price !== undefined && formatPrice(p.price, p.transactionType)} · {formatHeadline(p)}
                        </Link>
                        <span className="block truncate text-meta text-ink-500">
                          {[p.locality?.name, enquired ? `Enquired ${formatAgo(enquired.createdAt ?? '')}` : ''].filter(Boolean).join(' · ')}
                        </span>
                      </span>
                      {!l.archived && (
                        <Button variant="ghost" className="px-2" aria-label={`Remove ${p.title ?? formatHeadline(p)}`} onClick={() => void removeProperty(p.id ?? '')}>
                          ✕
                        </Button>
                      )}
                    </li>
                  )
                })}
              </ul>
            )}
          </section>
        </div>

        <div className="flex flex-col gap-4">
          <section aria-labelledby="sv-title" className="flex flex-col gap-2">
            <div className="flex items-center justify-between">
              <h2 id="sv-title" className="text-title font-semibold text-ink-900">Site visits</h2>
              {!l.archived && (
                <Button variant="ghost" onClick={() => setVisit({ kind: 'schedule', leadId: l.id, properties: interested })}>+ Schedule</Button>
              )}
            </div>
            {(l.siteVisits ?? []).length === 0 ? (
              <p className="text-meta text-ink-500">No visits yet.</p>
            ) : (
              (l.siteVisits ?? []).map((v) => <VisitRow key={v.id} visit={v} showLead={false} when={formatDayTime(v.scheduledAt)} />)
            )}
          </section>

          <section aria-labelledby="act-title" className="flex flex-col gap-3">
            <div className="flex items-center justify-between">
              <h2 id="act-title" className="text-title font-semibold text-ink-900">Activity</h2>
              {!l.archived && <Button variant="ghost" onClick={() => setNoteOpen(true)}>+ Note</Button>}
            </div>
            <Timeline lead={l} />
          </section>
        </div>
      </div>

      {/* Phone: sticky contact bar replaces the CRM bar */}
      <div className="fixed inset-x-0 bottom-0 z-20 flex gap-2 border-t border-line-200 bg-white p-2 pb-[max(0.5rem,env(safe-area-inset-bottom))] lg:hidden">
        <div className="flex-1">{contact}</div>
        <Button variant="ghost" aria-label="More actions" onClick={() => setMoreOpen(true)}>⋯ More</Button>
      </div>

      <Sheet open={moreOpen} onClose={() => setMoreOpen(false)} title="More actions">
        <div className="flex flex-col">
          {[
            ['Add note or log a call', () => setNoteOpen(true)],
            ['Schedule follow-up', () => setFollowUp({ kind: 'create', leadId: l.id })],
            ['Schedule visit', () => setVisit({ kind: 'schedule', leadId: l.id, properties: interested })],
            ['Change stage', () => setStageOpen(true)],
          ].map(([label, fn]) => (
            <button
              key={label as string}
              type="button"
              disabled={l.archived}
              className="h-12 rounded-md px-3 text-left text-body text-ink-900 hover:bg-primary-50 disabled:opacity-50"
              onClick={() => {
                setMoreOpen(false)
                ;(fn as () => void)()
              }}
            >
              {label as string}
            </button>
          ))}
          {!l.archived && (
            <Link to={`/crm/leads/${l.id}/edit`} className="flex h-12 items-center rounded-md px-3 text-body text-ink-900 hover:bg-primary-50">Edit lead</Link>
          )}
          <button type="button" className="h-12 rounded-md px-3 text-left text-body text-danger-600 hover:bg-primary-50" onClick={() => {
              if (l.archived) void setArchived(false)
              else {
                setMoreOpen(false)
                setConfirmArchive(true)
              }
            }}>
            {l.archived ? 'Restore lead' : 'Archive lead'}
          </button>
        </div>
      </Sheet>

      <Sheet open={confirmArchive} onClose={() => setConfirmArchive(false)} title="Archive this lead?">
        <p className="mb-4 text-body text-ink-700">
          It leaves your lists, and its open follow-ups and scheduled visits are cancelled. The history is kept and you can restore it later.
        </p>
        <div className="grid grid-cols-2 gap-2">
          <Button variant="secondary" onClick={() => setConfirmArchive(false)}>Keep</Button>
          <Button variant="danger" loading={archive.isPending} onClick={() => void setArchived(true)}>Archive</Button>
        </div>
      </Sheet>
      <StageSheet lead={l} open={stageOpen} onClose={() => setStageOpen(false)} />
      <NoteSheet leadId={l.id} open={noteOpen} onClose={() => setNoteOpen(false)} />
      <FollowUpSheet action={followUp} onClose={() => setFollowUp(null)} />
      <VisitSheet action={visit} onClose={() => setVisit(null)} />
      <AddPropertySheet lead={l} open={addProperty} onClose={() => setAddProperty(false)} />
      <AfterContactSheet lead={l} kind={after} onClose={() => setAfter(null)} />
    </div>
  )
}
