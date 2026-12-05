import { zodResolver } from '@hookform/resolvers/zod'
import { useForm, useWatch } from 'react-hook-form'
import { z } from 'zod'
import { REJECTION_REASONS } from '@/features/listings'
import { ApiError } from '@/shared/api/http'
import { errorMessage } from '@/shared/lib/errors'
import { Button, Select, Sheet, Textarea } from '@/shared/ui'
import { MODERATION_ERRORS, useModerationDecision } from './api'
import type { ListingAction } from './labels'


const COPY: Record<ListingAction, { title: string; confirm: string; hint: string }> = {
  APPROVE: { title: 'Approve listing', confirm: 'Approve', hint: 'It goes live now and expires after the city’s listing period.' },
  REJECT: { title: 'Reject listing', confirm: 'Reject', hint: 'The poster sees the reason and your note, and can fix and resubmit.' },
  SUSPEND: { title: 'Suspend listing', confirm: 'Suspend', hint: 'It is hidden from search until reinstated.' },
  REINSTATE: { title: 'Reinstate listing', confirm: 'Reinstate', hint: 'It returns to its status before the suspension (or Expired).' },
}

const needsReason = (a: ListingAction) => a === 'REJECT' || a === 'SUSPEND'

const schema = z.object({
  reasonCode: z.string(),
  note: z.string().max(1000, 'Keep the note under 1000 characters'),
})
type Form = z.infer<typeof schema>

interface Props {
  action: ListingAction
  publicId: string
  version?: number
  onClose: () => void
  onDone: (action: ListingAction) => void
  /** Called on 409 VERSION_CONFLICT "Reload" (refetch the listing). */
  onReload: () => void
}

export function DecisionDialog({ action, publicId, version, onClose, onDone, onReload }: Props) {
  const decide = useModerationDecision(publicId)
  const form = useForm<Form>({
    resolver: zodResolver(
      schema.refine((v) => !needsReason(action) || !!v.reasonCode, { path: ['reasonCode'], message: 'Choose a reason' }),
    ),
    defaultValues: { reasonCode: '', note: '' },
  })
  const copy = COPY[action]
  const conflict = decide.error instanceof ApiError && decide.error.code === 'VERSION_CONFLICT'
  const note = useWatch({ control: form.control, name: 'note' })

  const submit = form.handleSubmit((v) =>
    decide.mutate(
      {
        action,
        reasonCode: needsReason(action) ? v.reasonCode : undefined,
        note: v.note.trim() || undefined,
        version,
      },
      { onSuccess: () => onDone(action) },
    ),
  )

  return (
    <Sheet
      open
      title={copy.title}
      onClose={onClose}
      footer={
        conflict ? (
          // Reload closes (unmounts) the dialog, which also resets the failed mutation state.
          <Button block onClick={onReload}>Reload listing</Button>
        ) : (
          <div className="grid grid-cols-2 gap-2">
            <Button variant="secondary" onClick={onClose}>Cancel</Button>
            <Button variant={action === 'APPROVE' || action === 'REINSTATE' ? 'primary' : 'danger'} loading={decide.isPending} onClick={() => void submit()}>
              {copy.confirm}
            </Button>
          </div>
        )
      }
    >
      <form noValidate onSubmit={(e) => { e.preventDefault(); void submit() }} className="flex flex-col gap-4">
        <p className="text-meta text-ink-500">{copy.hint}</p>
        {needsReason(action) && (
          <Select label="Reason" error={form.formState.errors.reasonCode?.message} {...form.register('reasonCode')}>
            <option value="">Choose a reason</option>
            {REJECTION_REASONS.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </Select>
        )}
        <Textarea
          label={needsReason(action) ? 'Note to the poster (optional)' : 'Note (optional)'}
          maxLength={1000}
          error={form.formState.errors.note?.message}
          hint={`${note.length}/1000`}
          {...form.register('note')}
        />
        {decide.isError && (
          <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-danger-600">
            {errorMessage(decide.error, MODERATION_ERRORS)}
          </p>
        )}
      </form>
    </Sheet>
  )
}
