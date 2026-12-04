import type { ButtonHTMLAttributes } from 'react'
import { cx } from './cx'

type Variant = 'primary' | 'secondary' | 'ghost' | 'danger' | 'whatsapp'

const VARIANT: Record<Variant, string> = {
  primary:
    'bg-gradient-to-br from-primary-600 to-primary-500 text-white shadow-md shadow-primary-600/25 hover:-translate-y-px hover:shadow-glow enabled:active:translate-y-0 enabled:active:scale-[0.97]',
  secondary: 'border-[1.5px] border-primary-600 text-primary-600 bg-white hover:bg-primary-50 enabled:active:scale-[0.97]',
  ghost: 'text-primary-600 hover:bg-primary-50',
  danger: 'bg-danger-600 text-white hover:opacity-90',
  whatsapp: 'bg-whatsapp-600 text-white hover:bg-whatsapp-700 enabled:active:scale-[0.97]',
}

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant
  size?: 'md' | 'lg'
  loading?: boolean
  block?: boolean
}

export function Button({
  variant = 'primary',
  size = 'md',
  loading = false,
  block = false,
  disabled,
  className,
  children,
  type = 'button',
  ...rest
}: ButtonProps) {
  return (
    <button
      type={type}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={cx(
        'relative inline-flex items-center justify-center gap-2 rounded-md px-4 font-semibold transition-all duration-150 disabled:cursor-not-allowed disabled:opacity-50',
        size === 'lg' ? 'h-13 text-body' : 'h-11 text-meta',
        block && 'w-full',
        VARIANT[variant],
        className,
      )}
      {...rest}
    >
      <span className={cx('inline-flex items-center gap-2', loading && 'invisible')}>{children}</span>
      {loading && (
        <span className="absolute size-5 animate-spin rounded-full border-2 border-current border-t-transparent" aria-hidden />
      )}
    </button>
  )
}
