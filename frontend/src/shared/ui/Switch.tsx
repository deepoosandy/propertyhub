import { cx } from './cx'

interface SwitchProps {
  checked: boolean
  onChange: (checked: boolean) => void
  /** Accessible name, e.g. "Lucknow active". */
  label: string
  disabled?: boolean
}

export function Switch({ checked, onChange, label, disabled }: SwitchProps) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={cx(
        'relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary-600 disabled:opacity-50',
        checked ? 'bg-primary-600' : 'bg-line-200',
      )}
    >
      <span
        aria-hidden
        className={cx('inline-block size-5 rounded-full bg-white shadow-md transition', checked ? 'translate-x-6' : 'translate-x-1')}
      />
    </button>
  )
}
