import { useState, type ReactNode } from 'react'
import { useLocalities } from '@/features/locations'
import type { TransactionType } from '@/shared/api/types'
import { formatPrice, PROPERTY_TYPE_LABEL } from '@/shared/lib/format'
import { Button, Chip, Sheet } from '@/shared/ui'
import {
  BEDROOM_OPTIONS,
  BUDGET_STEPS,
  FURNISHING_OPTIONS,
  PROPERTY_TYPES,
  type SearchFilters,
} from '../filters'

const FURNISHING_LABEL = { UNFURNISHED: 'Unfurnished', SEMI_FURNISHED: 'Semi-furnished', FURNISHED: 'Furnished' } as const


function toggle<T>(list: T[], item: T): T[] {
  return list.includes(item) ? list.filter((x) => x !== item) : [...list, item]
}

function Group({ title, children }: { title: string; children: ReactNode }) {
  return (
    <fieldset className="flex flex-col gap-2 border-b border-line-200 pb-4">
      <legend className="mb-2 text-meta font-semibold text-ink-900">{title}</legend>
      {children}
    </fieldset>
  )
}

const selectCls = 'h-11 w-full rounded-sm border border-line-200 bg-white px-2 text-body'

interface FormProps {
  city: string
  value: SearchFilters
  onChange: (next: SearchFilters) => void
}

/** Number input that commits on blur / Enter, so typing doesn't fire a search per keystroke. */
function AreaInput({ label, value, onCommit }: { label: string; value?: number; onCommit: (v?: number) => void }) {
  const [text, setText] = useState(value?.toString() ?? '')
  const [synced, setSynced] = useState(value)
  if (synced !== value) {
    setSynced(value)
    setText(value?.toString() ?? '')
  }
  const commit = () => onCommit(text ? Number(text) : undefined)
  return (
    <label className="flex flex-col gap-1 text-meta">
      {label}
      <input
        type="number"
        inputMode="numeric"
        min={0}
        className={selectCls}
        value={text}
        onChange={(e) => setText(e.target.value)}
        onBlur={commit}
        onKeyDown={(e) => e.key === 'Enter' && commit()}
      />
    </label>
  )
}

/** Free-text `q` (contract: ≤ 100 chars, full-text on title/description); commits on blur / Enter. */
function KeywordInput({ value, onCommit }: { value?: string; onCommit: (v?: string) => void }) {
  const [text, setText] = useState(value ?? '')
  const [synced, setSynced] = useState(value)
  if (synced !== value) {
    setSynced(value)
    setText(value ?? '')
  }
  const commit = () => onCommit(text.trim() || undefined)
  return (
    <input
      type="search"
      aria-label="Keyword"
      placeholder="e.g. corner, park facing"
      maxLength={100}
      className={selectCls}
      value={text}
      onChange={(e) => setText(e.target.value)}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === 'Enter') {
          e.preventDefault()
          commit()
        }
      }}
    />
  )
}

export function FiltersForm({ city, value: draft, onChange }: FormProps) {
  const [localityQuery, setLocalityQuery] = useState('')
  const localities = useLocalities(city)
  const set = (patch: Partial<SearchFilters>) => onChange({ ...draft, ...patch })
  const tx: TransactionType = draft.transactionType ?? 'SALE'
  const steps = BUDGET_STEPS[tx]

  const visibleLocalities = (localities.data ?? []).filter(
    (l) => !localityQuery || l.name?.toLowerCase().includes(localityQuery.toLowerCase()),
  )

  return (
  <div className="flex flex-col gap-4">
      <Group title="Keyword">
        <KeywordInput value={draft.q} onCommit={(q) => set({ q })} />
      </Group>

      <Group title="Property type">
        <div className="flex flex-wrap gap-2">
          {PROPERTY_TYPES.map((t) => (
            <Chip className="lg:h-9 lg:px-3" key={t} selected={draft.propertyTypes.includes(t)} onClick={() => set({ propertyTypes: toggle(draft.propertyTypes, t) })}>
              {PROPERTY_TYPE_LABEL[t]}
            </Chip>
          ))}
        </div>
      </Group>

      <Group title="Budget">
        <div className="grid grid-cols-2 gap-2">
          <label className="flex flex-col gap-1 text-meta">
            Min
            <select
              className={selectCls}
              value={draft.minPrice ?? ''}
              onChange={(e) => set({ minPrice: e.target.value ? Number(e.target.value) : undefined })}
            >
              <option value="">No min</option>
              {steps.map((s) => (
                <option key={s} value={s} disabled={draft.maxPrice !== undefined && s > draft.maxPrice}>
                  {formatPrice(s, tx)}
                </option>
              ))}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-meta">
            Max
            <select
              className={selectCls}
              value={draft.maxPrice ?? ''}
              onChange={(e) => set({ maxPrice: e.target.value ? Number(e.target.value) : undefined })}
            >
              <option value="">No max</option>
              {steps.map((s) => (
                <option key={s} value={s} disabled={draft.minPrice !== undefined && s < draft.minPrice}>
                  {formatPrice(s, tx)}
                </option>
              ))}
            </select>
          </label>
        </div>
      </Group>

      <Group title="Bedrooms (BHK)">
        <div className="flex flex-wrap gap-2">
          {BEDROOM_OPTIONS.map((n) => (
            <Chip className="lg:h-9 lg:px-3" key={n} selected={draft.bedrooms.includes(n)} onClick={() => set({ bedrooms: toggle(draft.bedrooms, n) })}>
              {n} BHK
            </Chip>
          ))}
        </div>
      </Group>

      <Group title="Area (sq ft)">
        <div className="grid grid-cols-2 gap-2">
          <AreaInput label="Min" value={draft.minAreaSqft} onCommit={(v) => set({ minAreaSqft: v })} />
          <AreaInput label="Max" value={draft.maxAreaSqft} onCommit={(v) => set({ maxAreaSqft: v })} />
        </div>
      </Group>

      <Group title="Furnishing">
        <div className="flex flex-wrap gap-2">
          {FURNISHING_OPTIONS.map((f) => (
            <Chip className="lg:h-9 lg:px-3" key={f} selected={draft.furnishing === f} onClick={() => set({ furnishing: draft.furnishing === f ? undefined : f })}>
              {FURNISHING_LABEL[f]}
            </Chip>
          ))}
        </div>
      </Group>

      <Group title="Posted by">
        <div className="flex gap-2">
          {(['OWNER', 'BROKER'] as const).map((t) => (
            <Chip className="lg:h-9 lg:px-3" key={t} selected={draft.posterType === t} onClick={() => set({ posterType: draft.posterType === t ? undefined : t })}>
              {t === 'OWNER' ? 'Owner' : 'Broker'}
            </Chip>
          ))}
        </div>
      </Group>

      <Group title="Localities">
        <input
          type="search"
          placeholder="Search locality"
          aria-label="Search locality"
          className={selectCls}
          value={localityQuery}
          onChange={(e) => setLocalityQuery(e.target.value)}
        />
        <div className="flex max-h-56 flex-col overflow-y-auto">
          {visibleLocalities.map((l) => (
            <label key={l.slug} className="flex min-h-11 items-center gap-3 text-body">
              <input
                type="checkbox"
                className="size-5 accent-primary-600"
                checked={!!l.slug && draft.localities.includes(l.slug)}
                onChange={() => l.slug && set({ localities: toggle(draft.localities, l.slug) })}
              />
              {l.name}
            </label>
          ))}
        </div>
      </Group>
    </div>
  )
}

export const EMPTY_FILTERS = (f: SearchFilters): SearchFilters => ({
  transactionType: f.transactionType,
  propertyTypes: [],
  localities: [],
  bedrooms: [],
  sort: f.sort,
})

interface SheetProps {
  open: boolean
  city: string
  value: SearchFilters
  onApply: (next: SearchFilters) => void
  onClose: () => void
}

/** Mobile/tablet: edits a draft; nothing is applied until "Show results". */
export function FiltersSheet({ open, city, value, onApply, onClose }: SheetProps) {
  const [draft, setDraft] = useState(value)
  return (
    <Sheet
      open={open}
      title="Filters"
      desktop="side"
      onClose={() => {
        setDraft(value)
        onClose()
      }}
      footer={
        <div className="grid grid-cols-2 gap-2">
          <Button variant="secondary" onClick={() => setDraft(EMPTY_FILTERS(draft))}>
            Clear
          </Button>
          <Button onClick={() => onApply(draft)}>Show results</Button>
        </div>
      }
    >
      <FiltersForm city={city} value={draft} onChange={setDraft} />
    </Sheet>
  )
}
