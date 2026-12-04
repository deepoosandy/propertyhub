import type { ButtonHTMLAttributes } from 'react'
import { cx } from './cx'

interface ChipProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  selected?: boolean
  onRemove?: () => void
}

/** Filter toggle chip. With `onRemove` it renders as an active-filter chip with ✕. */
export function Chip({ selected = false, onRemove, className, children, ...rest }: ChipProps) {
  if (onRemove) {
    return (
      <button
        type="button"
        onClick={onRemove}
        aria-label={`Remove filter ${typeof children === 'string' ? children : ''}`.trim()}
        className={cx(
          'inline-flex h-9 shrink-0 items-center gap-1 rounded-full border border-primary-600 bg-primary-50 px-3 text-meta text-primary-700',
          className,
        )}
      >
        {children} <span aria-hidden>✕</span>
      </button>
    )
  }
  return (
    <button
      type="button"
      aria-pressed={selected}
      className={cx(
        'inline-flex h-11 shrink-0 items-center rounded-full border px-4 text-meta transition-colors active:scale-[0.97]',
        selected
          ? 'border-primary-600 bg-primary-50 font-semibold text-primary-700'
          : 'border-line-200 bg-white text-ink-700 hover:border-primary-600 hover:text-primary-600',
        className,
      )}
      {...rest}
    >
      {children}
    </button>
  )
}
