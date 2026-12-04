import { forwardRef, useId, type ReactNode, type SelectHTMLAttributes } from 'react'
import { cx } from './cx'

interface SelectProps extends SelectHTMLAttributes<HTMLSelectElement> {
  label: string
  error?: string
  hint?: ReactNode
}

export const Select = forwardRef<HTMLSelectElement, SelectProps>(function Select({ label, error, hint, className, children, ...rest }, ref) {
  const id = useId()
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-meta font-medium text-ink-900">{label}</label>
      <select
        ref={ref}
        id={id}
        aria-invalid={!!error || undefined}
        aria-describedby={error ? `${id}-error` : undefined}
        className={cx('h-11 w-full rounded-sm border bg-white px-3 text-body text-ink-900', error ? 'border-danger-600' : 'border-line-200', className)}
        {...rest}
      >
        {children}
      </select>
      {error ? (
        <p id={`${id}-error`} className="text-meta text-danger-600">{error}</p>
      ) : (
        hint && <p className="text-meta text-ink-500">{hint}</p>
      )}
    </div>
  )
})
