import type { ReactNode } from 'react'
import { cx } from './cx'

const TONE = {
  featured: 'bg-accent-500 text-ink-900',
  verified: 'bg-success-600 text-white',
  neutral: 'bg-line-200 text-ink-700',
} as const

export function Badge({ tone = 'neutral', children }: { tone?: keyof typeof TONE; children: ReactNode }) {
  return (
    <span className={cx('inline-flex items-center rounded-sm px-2 py-0.5 text-caption font-medium', TONE[tone])}>
      {children}
    </span>
  )
}
