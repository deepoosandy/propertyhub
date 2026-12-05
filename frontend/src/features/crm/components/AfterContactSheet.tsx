import { useState } from 'react'
import type { Lead } from '@/shared/api/types'
import { Button, Sheet, Textarea, useToast } from '@/shared/ui'
import { useCreateFollowUp, useLogActivity, useUpdateLead } from '../api'
import { useMutationErrorText } from '../useMutationErrorText'
import { WhenPicker } from './FollowUpSheet'

interface Props {
  lead: Pick<Lead, 'id' | 'stage' | 'version' | 'contactName'>
  kind: 'CALL' | 'WHATSAPP' | null
  onClose: () => void
}

/** "How did it go?" after Call/WhatsApp: optional note, mark Contacted (NEW only), follow-up. Nothing required. */
export function AfterContactSheet({ lead, kind, onClose }: Props) {
  const [note, setNote] = useState('')
  const [contacted, setContacted] = useState(lead.stage === 'NEW')
  const [when, setWhen] = useState<string>()
  const [error, setError] = useState<string>()
  const [saving, setSaving] = useState(false)
  const logActivity = useLogActivity()
  const updateLead = useUpdateLead()
  const createFollowUp = useCreateFollowUp()
  const toast = useToast()
  const errorText = useMutationErrorText()

  function close() {
    setNote('')
    setWhen(undefined)
    setError(undefined)
    onClose()
  }

  async function save() {
    setSaving(true)
    setError(undefined)
    try {
      if (note.trim()) await logActivity.mutateAsync({ leadId: lead.id, type: 'NOTE', body: note.trim() })
      if (contacted && lead.stage === 'NEW') await updateLead.mutateAsync({ id: lead.id, version: lead.version, stage: 'CONTACTED' })
      if (when) await createFollowUp.mutateAsync({ leadId: lead.id, dueAt: when })
      toast.show('Saved.')
      close()
    } catch (e) {
      setError(errorText(e))
    } finally {
      setSaving(false)
    }
  }

  const who = lead.contactName || 'the lead'
  return (
    <Sheet open={kind !== null} onClose={close} title={kind === 'WHATSAPP' ? `WhatsApp with ${who}` : `Call with ${who}`}>
      <div className="flex flex-col gap-4">
        <p className="text-meta text-ink-500">How did it go? Everything here is optional.</p>
        <Textarea label="Note (optional)" maxLength={2000} value={note} onChange={(e) => setNote(e.target.value)} hint={`${note.length}/2000`} />
        {lead.stage === 'NEW' && (
          <label className="flex min-h-11 items-center gap-3">
            <input type="checkbox" className="size-5 accent-primary-600" checked={contacted} onChange={(e) => setContacted(e.target.checked)} />
            <span className="text-body text-ink-900">Mark as Contacted</span>
          </label>
        )}
        <WhenPicker value={when} onChange={setWhen} />
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
        <div className="grid grid-cols-2 gap-2">
          <Button variant="secondary" onClick={close}>Skip</Button>
          <Button loading={saving} onClick={() => void save()}>Save</Button>
        </div>
      </div>
    </Sheet>
  )
}
