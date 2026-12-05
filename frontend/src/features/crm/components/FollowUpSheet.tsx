import { useState } from 'react'
import type { FollowUp } from '@/shared/api/types'
import { formatDayTime } from '@/shared/lib/format'
import { Button, Chip, Input, Sheet, Textarea, useToast } from '@/shared/ui'
import { useCreateFollowUp, useUpdateFollowUp } from '../api'
import { fromLocalInput, quickPicks } from '../time'
import { useMutationErrorText } from '../useMutationErrorText'

export type FollowUpAction =
  | { kind: 'create'; leadId: string }
  | { kind: 'reschedule'; followUp: FollowUp }
  | { kind: 'done'; followUp: FollowUp }
  | { kind: 'cancel'; followUp: FollowUp }

const TITLE: Record<FollowUpAction['kind'], string> = {
  create: 'Schedule follow-up',
  reschedule: 'Reschedule follow-up',
  done: 'Follow-up done',
  cancel: 'Cancel this follow-up?',
}

/** Quick picks + "Pick…" date/time (IST). Returns the chosen ISO instant via onChange. */
export function WhenPicker({ value, onChange, error }: { value: string | undefined; onChange: (iso: string | undefined) => void; error?: string }) {
  const [custom, setCustom] = useState(false)
  const [local, setLocal] = useState('')
  const picks = quickPicks()
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-1 text-meta font-medium text-ink-900">When</legend>
      <div className="flex flex-wrap gap-2">
        {picks.map((p) => (
          <Chip
            key={p.label}
            selected={!custom && value === p.at.toISOString()}
            onClick={() => {
              setCustom(false)
              onChange(p.at.toISOString())
            }}
          >
            {p.label}
          </Chip>
        ))}
        <Chip
          selected={custom}
          onClick={() => {
            setCustom(true)
            onChange(fromLocalInput(local))
          }}
        >
          Pick date & time
        </Chip>
      </div>
      {custom && (
        <Input
          label="Date and time"
          type="datetime-local"
          value={local}
          onChange={(e) => {
            setLocal(e.target.value)
            onChange(fromLocalInput(e.target.value))
          }}
        />
      )}
      {value && !custom && <p className="text-meta text-ink-500">{formatDayTime(value)}</p>}
      {error && <p className="text-meta text-danger-600">{error}</p>}
    </fieldset>
  )
}

export function FollowUpSheet({ action, onClose }: { action: FollowUpAction | null; onClose: () => void }) {
  const [when, setWhen] = useState<string>()
  const [note, setNote] = useState('')
  const [hint, setHint] = useState<string>()
  const [next, setNext] = useState<string | null>(null) // leadId: after DONE, offer the next one
  const create = useCreateFollowUp()
  const update = useUpdateFollowUp()
  const toast = useToast()
  const errorText = useMutationErrorText()
  const [error, setError] = useState<string>()

  function close() {
    setWhen(undefined)
    setNote('')
    setHint(undefined)
    setError(undefined)
    setNext(null)
    onClose()
  }

  const current: FollowUpAction | null = next ? { kind: 'create', leadId: next } : action
  if (!current) return <Sheet open={false} title="" onClose={close}>{null}</Sheet>

  async function run(fn: () => Promise<unknown>, done: string, after?: () => void) {
    setError(undefined)
    try {
      await fn()
      toast.show(done)
      if (after) after()
      else close()
    } catch (e) {
      setError(errorText(e))
    }
  }

  function needsFuture(): boolean {
    if (!when) {
      setHint('Pick a date and time.')
      return true
    }
    if (Date.parse(when) <= Date.now()) {
      setHint('Pick a time in the future.')
      return true
    }
    setHint(undefined)
    return false
  }

  const pending = create.isPending || update.isPending
  const title = next ? 'Schedule the next one?' : TITLE[current.kind]

  return (
    <Sheet open onClose={close} title={title}>
      <form
        noValidate
        className="flex flex-col gap-4"
        onSubmit={(e) => {
          e.preventDefault()
          if (current.kind === 'create') {
            if (needsFuture()) return
            void run(() => create.mutateAsync({ leadId: current.leadId, dueAt: when!, note: note.trim() || undefined }), 'Follow-up scheduled.')
          } else if (current.kind === 'reschedule') {
            if (needsFuture()) return
            void run(() => update.mutateAsync({ id: current.followUp.id, dueAt: when!, note: note.trim() || undefined }), 'Follow-up rescheduled.')
          } else if (current.kind === 'done') {
            const leadId = current.followUp.leadId
            void run(() => update.mutateAsync({ id: current.followUp.id, status: 'DONE', note: note.trim() || undefined }), 'Follow-up done.', () => {
              setNote('')
              setNext(leadId)
            })
          } else {
            void run(() => update.mutateAsync({ id: current.followUp.id, status: 'CANCELLED' }), 'Follow-up cancelled.')
          }
        }}
      >
        {(current.kind === 'create' || current.kind === 'reschedule') && <WhenPicker value={when} onChange={setWhen} error={hint} />}
        {current.kind === 'cancel' ? (
          <p className="text-body text-ink-700">The reminder for {formatDayTime(current.followUp.dueAt)} will be withdrawn.</p>
        ) : (
          <Textarea
            label={current.kind === 'done' ? 'How did it go? (optional)' : 'Note (optional)'}
            maxLength={current.kind === 'done' ? 1000 : 500}
            value={note}
            onChange={(e) => setNote(e.target.value)}
            hint={`${note.length}/${current.kind === 'done' ? 1000 : 500}`}
          />
        )}
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
        <div className="flex gap-2">
          {next && <Button variant="secondary" className="flex-1" onClick={close}>Not now</Button>}
          <Button type="submit" size="lg" className="flex-1" variant={current.kind === 'cancel' ? 'danger' : 'primary'} loading={pending}>
            {current.kind === 'create' ? 'Schedule' : current.kind === 'reschedule' ? 'Reschedule' : current.kind === 'done' ? 'Mark done' : 'Cancel follow-up'}
          </Button>
        </div>
      </form>
    </Sheet>
  )
}
