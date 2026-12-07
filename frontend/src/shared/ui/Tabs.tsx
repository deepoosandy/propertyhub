import { cx } from './cx'

interface TabsProps<T extends string> {
  label: string
  value: T
  options: ReadonlyArray<{ value: T; label: string }>
  onChange: (value: T) => void
  className?: string
  /** Optional ARIA wiring: tab ids become `${idPrefix}-${value}`, each tab controls `panelId`. */
  idPrefix?: string
  panelId?: string
}

/** Underlined tab row; scrolls horizontally on narrow screens. Arrow keys move between tabs. */
export function Tabs<T extends string>({ label, value, options, onChange, className, idPrefix, panelId }: TabsProps<T>) {
  return (
    <div
      role="tablist"
      aria-label={label}
      className={cx('flex overflow-x-auto border-b border-line-200 [scrollbar-width:none]', className)}
      onKeyDown={(e) => {
        if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return
        const i = options.findIndex((o) => o.value === value)
        const n = (i + (e.key === 'ArrowRight' ? 1 : options.length - 1)) % options.length
        const next = options[n]
        if (!next) return
        onChange(next.value)
        e.currentTarget.querySelectorAll<HTMLButtonElement>('[role="tab"]')[n]?.focus()
      }}
    >
      {options.map((o) => {
        const selected = o.value === value
        return (
          <button
            key={o.value}
            type="button"
            role="tab"
            id={idPrefix ? `${idPrefix}-${o.value}` : undefined}
            aria-controls={panelId}
            aria-selected={selected}
            tabIndex={selected ? 0 : -1}
            onClick={() => onChange(o.value)}
            className={cx(
              '-mb-px h-11 shrink-0 rounded-t-md border-b-2 px-4 text-meta font-semibold transition-colors',
              selected
                ? 'border-primary-600 bg-primary-50 text-primary-600'
                : 'border-transparent text-ink-500 hover:bg-primary-50/60 hover:text-primary-600',
            )}
          >
            {o.label}
          </button>
        )
      })}
    </div>
  )
}
