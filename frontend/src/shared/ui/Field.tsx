import { forwardRef, useId, type InputHTMLAttributes, type ReactNode, type TextareaHTMLAttributes } from 'react'
import { cx } from './cx'

interface FieldShellProps {
  id: string
  label: string
  error?: string
  hint?: ReactNode
  children: ReactNode
}

function FieldShell({ id, label, error, hint, children }: FieldShellProps) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-meta font-medium text-ink-900">
        {label}
      </label>
      {children}
      {error ? (
        <p id={`${id}-error`} className="text-meta text-danger-600">
          {error}
        </p>
      ) : (
        hint && <p className="text-meta text-ink-500">{hint}</p>
      )}
    </div>
  )
}

const control = (error?: string) =>
  cx(
    'w-full rounded-sm border bg-white px-3 text-body text-ink-900 placeholder:text-ink-500',
    error ? 'border-danger-600' : 'border-line-200',
  )

interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string
  error?: string
  hint?: ReactNode
}

export const Input = forwardRef<HTMLInputElement, InputProps>(function Input({ label, error, hint, className, ...rest }, ref) {
  const id = useId()
  return (
    <FieldShell id={id} label={label} error={error} hint={hint}>
      <input
        ref={ref}
        id={id}
        aria-invalid={!!error || undefined}
        aria-describedby={error ? `${id}-error` : undefined}
        className={cx(control(error), 'h-11', className)}
        {...rest}
      />
    </FieldShell>
  )
})

/** Indian mobile number: fixed +91 prefix, 10 digits. Value is the 10 digits only. */
export const PhoneInput = forwardRef<HTMLInputElement, Omit<InputProps, 'type'>>(function PhoneInput(
  { label, error, hint, ...rest },
  ref,
) {
  const id = useId()
  return (
    <FieldShell id={id} label={label} error={error} hint={hint}>
      <div className={cx(control(error), 'flex h-11 items-center gap-2 px-0')}>
        <span className="border-r border-line-200 px-3 text-ink-500">+91</span>
        <input
          ref={ref}
          id={id}
          type="tel"
          inputMode="numeric"
          autoComplete="tel-national"
          maxLength={10}
          aria-invalid={!!error || undefined}
          aria-describedby={error ? `${id}-error` : undefined}
          className="h-full flex-1 bg-transparent pr-3 outline-none"
          {...rest}
        />
      </div>
    </FieldShell>
  )
})

interface TextareaProps extends TextareaHTMLAttributes<HTMLTextAreaElement> {
  label: string
  error?: string
  hint?: ReactNode
}

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaProps>(function Textarea(
  { label, error, hint, className, ...rest },
  ref,
) {
  const id = useId()
  return (
    <FieldShell id={id} label={label} error={error} hint={hint}>
      <textarea
        ref={ref}
        id={id}
        aria-invalid={!!error || undefined}
        aria-describedby={error ? `${id}-error` : undefined}
        className={cx(control(error), 'min-h-24 py-2', className)}
        {...rest}
      />
    </FieldShell>
  )
})
