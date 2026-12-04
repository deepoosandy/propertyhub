import { useRef } from 'react'
import { cx } from './cx'

interface OtpInputProps {
  value: string
  onChange: (value: string) => void
  length?: number
  error?: string
  label?: string
}

/** 6 single-digit boxes; supports SMS autofill (`one-time-code`) and paste. */
export function OtpInput({ value, onChange, length = 6, error, label = 'One-time code' }: OtpInputProps) {
  const refs = useRef<Array<HTMLInputElement | null>>([])
  const digits = Array.from({ length }, (_, i) => value[i] ?? '')

  function setFrom(index: number, raw: string) {
    const clean = raw.replace(/\D/g, '')
    if (!clean) {
      onChange(value.slice(0, index))
      return
    }
    const next = (value.slice(0, index) + clean).slice(0, length)
    onChange(next)
    refs.current[Math.min(next.length, length - 1)]?.focus()
  }

  return (
    <fieldset className="flex flex-col gap-1">
      <legend className="mb-1 text-meta font-medium text-ink-900">{label}</legend>
      <div className="flex gap-2">
        {digits.map((d, i) => (
          <input
            key={i}
            ref={(el) => {
              refs.current[i] = el
            }}
            value={d}
            inputMode="numeric"
            autoComplete={i === 0 ? 'one-time-code' : 'off'}
            aria-label={`Digit ${i + 1}`}
            maxLength={i === 0 ? length : 1}
            onChange={(e) => setFrom(i, e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Backspace' && !d && i > 0) {
                onChange(value.slice(0, i - 1))
                refs.current[i - 1]?.focus()
              }
            }}
            className={cx(
              'h-12 w-11 rounded-sm border bg-white text-center text-title text-ink-900',
              error ? 'border-danger-600' : 'border-line-200',
            )}
          />
        ))}
      </div>
      {error && <p className="text-meta text-danger-600">{error}</p>}
    </fieldset>
  )
}
