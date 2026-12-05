import { useState } from 'react'
import { ApiError } from '@/shared/api/http'
import type { Lead, LeadStage } from '@/shared/api/types'
import { Button, Select, Sheet, Textarea, useToast } from '@/shared/ui'
import { useUpdateLead } from '../api'
import { CRM_ERRORS, LOST_REASONS, STAGE_LABEL, STAGES } from '../labels'
import { crmErrorText } from '../useMutationErrorText'

interface Props {
  lead: Pick<Lead, 'id' | 'stage' | 'version' | 'contactName'>
  open: boolean
  onClose: () => void
}

type Step = { kind: 'pick' } | { kind: 'lost' } | { kind: 'won' }

/** Stage picker: any move (incl. reopen); LOST asks for a reason, WON asks for confirmation. */
export function StageSheet({ lead, open, onClose }: Props) {
  const [step, setStep] = useState<Step>({ kind: 'pick' })
  const [reason, setReason] = useState('')
  const [note, setNote] = useState('')
  const [reasonError, setReasonError] = useState<string>()
  const update = useUpdateLead()
  const toast = useToast()

  function close() {
    setStep({ kind: 'pick' })
    setReason('')
    setNote('')
    setReasonError(undefined)
    update.reset()
    onClose()
  }

  async function apply(stage: LeadStage, extra: { lostReason?: string; lostNote?: string } = {}) {
    try {
      await update.mutateAsync({ id: lead.id, version: lead.version, stage, ...extra })
      toast.show(stage === 'WON' ? 'Lead marked as won.' : stage === 'LOST' ? 'Lead marked as lost.' : 'Stage updated.')
      close()
    } catch (e) {
      // Stale version: the lead is refetched (mutation onSettled); tell the user and close.
      if (e instanceof ApiError && e.code === 'VERSION_CONFLICT') {
        toast.show(CRM_ERRORS.VERSION_CONFLICT!, 'error')
        close()
      }
    }
  }

  function pick(stage: LeadStage) {
    if (stage === 'LOST') return setStep({ kind: 'lost' })
    if (stage === 'WON' && lead.stage !== 'WON') return setStep({ kind: 'won' })
    if (stage === lead.stage) return close()
    void apply(stage)
  }

  const errorText = update.error instanceof ApiError && update.error.code === 'VERSION_CONFLICT' ? undefined : crmErrorText(update.error)
  const error = errorText && <p role="alert" className="text-meta text-danger-600">{errorText}</p>

  const title = step.kind === 'lost' ? 'Why was this lead lost?' : step.kind === 'won' ? 'Mark as won?' : 'Move to'

  return (
    <Sheet open={open} onClose={close} title={title}>
      {step.kind === 'pick' && (
        <div className="flex flex-col gap-1" role="group" aria-label={`Stage for ${lead.contactName ?? 'lead'}`}>
          {STAGES.map((s) => (
            <button
              key={s}
              type="button"
              aria-current={s === lead.stage || undefined}
              disabled={update.isPending}
              onClick={() => pick(s)}
              className="flex h-12 items-center justify-between rounded-md px-3 text-left text-body text-ink-900 hover:bg-primary-50 disabled:opacity-50"
            >
              {STAGE_LABEL[s]}
              {s === lead.stage && <span className="text-primary-600" aria-label="current stage">✓</span>}
            </button>
          ))}
          {error}
        </div>
      )}

      {step.kind === 'lost' && (
        <form
          noValidate
          className="flex flex-col gap-4"
          onSubmit={(e) => {
            e.preventDefault()
            if (!reason) return setReasonError('Tell us why this lead was lost.')
            void apply('LOST', { lostReason: reason, lostNote: note.trim() || undefined })
          }}
        >
          <Select
            label="Reason"
            value={reason}
            error={reasonError}
            onChange={(e) => {
              setReason(e.target.value)
              setReasonError(undefined)
            }}
          >
            <option value="">Choose a reason</option>
            {LOST_REASONS.map(([code, label]) => (
              <option key={code} value={code}>{label}</option>
            ))}
          </Select>
          <Textarea label="Note (optional)" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} hint={`${note.length}/500`} />
          {error}
          <Button type="submit" variant="danger" size="lg" block loading={update.isPending}>Mark as lost</Button>
        </form>
      )}

      {step.kind === 'won' && (
        <div className="flex flex-col gap-4">
          <p className="text-body text-ink-700">Mark the lead {lead.contactName ? `“${lead.contactName}”` : ''} as won?</p>
          {error}
          <div className="grid grid-cols-2 gap-2">
            <Button variant="secondary" onClick={() => setStep({ kind: 'pick' })}>Back</Button>
            <Button loading={update.isPending} onClick={() => void apply('WON')}>Mark as won</Button>
          </div>
        </div>
      )}
    </Sheet>
  )
}
