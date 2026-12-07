import { useState } from 'react'
import type { PropertySummary, SiteVisit } from '@/shared/api/types'
import { formatDayTime, formatHeadline, formatPrice } from '@/shared/lib/format'
import { Button, Input, Sheet, Textarea, useToast } from '@/shared/ui'
import { useCreateVisit, useUpdateVisit } from '../api'
import { fromLocalInput } from '../time'
import { useMutationErrorText } from '../useMutationErrorText'
import { APP_NAME } from '@/shared/config/brand'

export type VisitAction =
  | { kind: 'schedule'; leadId: string; properties: PropertySummary[] }
  | { kind: 'complete' | 'no-show' | 'cancel' | 'reschedule'; visit: SiteVisit }

const TITLE: Record<VisitAction['kind'], string> = {
  schedule: 'Schedule site visit',
  complete: 'Visit completed',
  'no-show': 'Mark as no-show?',
  cancel: 'Cancel this visit?',
  reschedule: 'Reschedule visit',
}
const DONE: Record<VisitAction['kind'], string> = {
  schedule: 'Site visit scheduled.',
  complete: 'Visit marked completed.',
  'no-show': 'Visit marked as no-show.',
  cancel: 'Visit cancelled.',
  reschedule: 'Visit rescheduled.',
}

const propertyLabel = (p: PropertySummary) =>
  [p.price !== undefined ? formatPrice(p.price, p.transactionType) : '', formatHeadline(p), p.locality?.name].filter(Boolean).join(' · ')

export function VisitSheet({ action, onClose }: { action: VisitAction | null; onClose: () => void }) {
  const [when, setWhen] = useState('')
  const [propertyId, setPropertyId] = useState('')
  const [note, setNote] = useState('')
  const [rating, setRating] = useState<number>()
  const [hint, setHint] = useState<string>()
  const [error, setError] = useState<string>()
  const create = useCreateVisit()
  const update = useUpdateVisit()
  const toast = useToast()
  const errorText = useMutationErrorText()

  function close() {
    setWhen('')
    setPropertyId('')
    setNote('')
    setRating(undefined)
    setHint(undefined)
    setError(undefined)
    onClose()
  }
  if (!action) return <Sheet open={false} title="" onClose={close}>{null}</Sheet>
  const a = action

  async function submit() {
    setError(undefined)
    let scheduledAt: string | undefined
    if (a.kind === 'schedule' || a.kind === 'reschedule') {
      scheduledAt = fromLocalInput(when)
      if (!scheduledAt) return setHint('Pick a date and time.')
      if (Date.parse(scheduledAt) <= Date.now()) return setHint('Pick a time in the future.')
      setHint(undefined)
    }
    const outcomeNote = note.trim() || undefined
    try {
      if (a.kind === 'schedule') {
        await create.mutateAsync({ leadId: a.leadId, scheduledAt: scheduledAt!, propertyId: propertyId || undefined, note: outcomeNote })
      } else if (a.kind === 'reschedule') {
        await update.mutateAsync({ id: a.visit.id, scheduledAt: scheduledAt! })
      } else {
        const status = a.kind === 'complete' ? 'COMPLETED' : a.kind === 'no-show' ? 'NO_SHOW' : 'CANCELLED'
        await update.mutateAsync({ id: a.visit.id, status, outcomeNote, feedbackRating: a.kind === 'complete' ? rating : undefined })
      }
      toast.show(DONE[a.kind])
      close()
    } catch (e) {
      setError(errorText(e))
    }
  }

  const noteLimit = a.kind === 'schedule' ? 500 : 1000

  return (
    <Sheet open onClose={close} title={TITLE[a.kind]}>
      <form
        noValidate
        className="flex flex-col gap-4"
        onSubmit={(e) => {
          e.preventDefault()
          void submit()
        }}
      >
        {a.kind !== 'schedule' && (
          <p className="text-meta text-ink-500">
            {a.visit.leadName} · {formatDayTime(a.visit.scheduledAt)}
            {a.visit.property && ` · ${propertyLabel(a.visit.property)}`}
          </p>
        )}
        {(a.kind === 'schedule' || a.kind === 'reschedule') && (
          <Input label="Date and time" type="datetime-local" value={when} error={hint} onChange={(e) => setWhen(e.target.value)} />
        )}
        {a.kind === 'schedule' && (
          <fieldset className="flex flex-col gap-1">
            <legend className="mb-1 text-meta font-medium text-ink-900">Property</legend>
            {[...a.properties.map((p) => ({ id: p.id ?? '', label: propertyLabel(p) })), { id: '', label: `Other / not on ${APP_NAME}` }].map((o) => (
              <label key={o.id || 'other'} className="flex min-h-11 items-center gap-3 rounded-md px-2 hover:bg-primary-50">
                <input type="radio" name="visit-property" className="size-5 accent-primary-600" checked={propertyId === o.id} onChange={() => setPropertyId(o.id)} />
                <span className="text-body text-ink-900">{o.label}</span>
              </label>
            ))}
          </fieldset>
        )}
        {a.kind === 'complete' && (
          <fieldset className="flex flex-col gap-1">
            <legend className="mb-1 text-meta font-medium text-ink-900">How interested was the buyer? (optional)</legend>
            <div className="flex gap-1">
              {[1, 2, 3, 4, 5].map((n) => (
                <label key={n} className="flex size-11 cursor-pointer items-center justify-center rounded-md text-display has-focus-visible:ring-2 has-focus-visible:ring-primary-600">
                  <input type="radio" name="visit-rating" className="sr-only" aria-label={`${n} of 5`} checked={rating === n} onChange={() => setRating(n)} />
                  <span aria-hidden className={rating !== undefined && n <= rating ? 'text-accent-700' : 'text-line-200'}>★</span>
                </label>
              ))}
            </div>
          </fieldset>
        )}
        {a.kind !== 'reschedule' && (
          <Textarea
            label={a.kind === 'schedule' ? 'Note (optional)' : a.kind === 'complete' ? 'Outcome (optional)' : 'Reason (optional)'}
            maxLength={noteLimit}
            value={note}
            onChange={(e) => setNote(e.target.value)}
            hint={`${note.length}/${noteLimit}`}
          />
        )}
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
        <Button
          type="submit"
          size="lg"
          block
          variant={a.kind === 'cancel' || a.kind === 'no-show' ? 'danger' : 'primary'}
          loading={create.isPending || update.isPending}
        >
          {a.kind === 'schedule' ? 'Schedule visit' : a.kind === 'reschedule' ? 'Reschedule' : a.kind === 'complete' ? 'Save' : a.kind === 'no-show' ? 'Mark no-show' : 'Cancel visit'}
        </Button>
      </form>
    </Sheet>
  )
}
