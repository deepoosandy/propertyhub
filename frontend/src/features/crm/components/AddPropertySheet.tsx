import { useEffect, useState } from 'react'
import type { Lead } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatHeadline, formatPrice } from '@/shared/lib/format'
import { Button, Input, Sheet, Skeleton, Tabs, useToast } from '@/shared/ui'
import { usePropertyPicker, useUpdateLead } from '../api'
import { useMutationErrorText } from '../useMutationErrorText'

interface Props {
  lead: Pick<Lead, 'id' | 'version' | 'city' | 'interestedProperties'>
  open: boolean
  onClose: () => void
}

/** Adds a listing to the lead's interested properties: own listings or search (ACTIVE) in the lead's city. */
export function AddPropertySheet({ lead, open, onClose }: Props) {
  const [source, setSource] = useState<'mine' | 'search'>('mine')
  const [text, setText] = useState('')
  const [q, setQ] = useState('')
  const [error, setError] = useState<string>()
  const picker = usePropertyPicker(source, lead.city?.slug, q)
  const update = useUpdateLead()
  const toast = useToast()
  const errorText = useMutationErrorText()
  const current = (lead.interestedProperties ?? []).map((p) => p.id ?? '').filter(Boolean)

  useEffect(() => {
    const t = setTimeout(() => setQ(text.trim()), 300)
    return () => clearTimeout(t)
  }, [text])

  async function add(id: string) {
    setError(undefined)
    try {
      await update.mutateAsync({ id: lead.id, version: lead.version, interestedPropertyIds: [...current, id] })
      toast.show('Property added.')
      onClose()
    } catch (e) {
      setError(errorText(e))
    }
  }

  const items = (picker.data?.items ?? []).filter((p) => p.id && !current.includes(p.id))
  return (
    <Sheet open={open} onClose={onClose} title="Add a property">
      <div className="flex flex-col gap-3">
        <Tabs
          label="Find a listing"
          value={source}
          onChange={setSource}
          options={[
            { value: 'mine', label: 'My listings' },
            { value: 'search', label: `Search${lead.city?.name ? ` in ${lead.city.name}` : ''}` },
          ]}
        />
        {source === 'search' && (
          <Input label="Search listings" placeholder="Locality, project or keyword" value={text} onChange={(e) => setText(e.target.value)} />
        )}
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
        {picker.isPending ? (
          <Skeleton className="h-16 w-full" />
        ) : picker.isError ? (
          <p role="alert" className="text-meta text-danger-600">{errorMessage(picker.error)}</p>
        ) : items.length === 0 ? (
          <p className="py-4 text-center text-meta text-ink-500">No listings to add.</p>
        ) : (
          <ul className="flex flex-col gap-2">
            {items.map((p) => (
              <li key={p.id} className="flex items-center justify-between gap-2 rounded-md border border-line-200 p-2">
                <span className="min-w-0">
                  <span className="block truncate text-meta font-semibold text-ink-900">
                    {p.price !== undefined && formatPrice(p.price, p.transactionType)} · {formatHeadline(p)}
                  </span>
                  <span className="block truncate text-meta text-ink-500">{p.locality?.name ?? p.title}</span>
                </span>
                <Button variant="secondary" aria-label={`Add ${p.title ?? formatHeadline(p)}`} loading={update.isPending && update.variables?.interestedPropertyIds?.includes(p.id!)} onClick={() => void add(p.id!)}>
                  Add
                </Button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Sheet>
  )
}
