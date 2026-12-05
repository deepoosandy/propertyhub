import type { LeadStage } from '@/shared/api/types'
import { cx } from '@/shared/ui'
import { STAGE_LABEL } from '../labels'

const STYLE: Record<LeadStage, string> = {
  NEW: 'bg-primary-50 text-primary-700',
  CONTACTED: 'bg-line-200 text-ink-700',
  SITE_VISIT_SCHEDULED: 'bg-accent-50 text-accent-700',
  NEGOTIATION: 'bg-primary-100 text-primary-900',
  WON: 'border border-line-200 bg-white text-ink-900',
  LOST: 'border border-line-200 bg-white text-danger-600',
}

/** Stage as text + colour (never colour alone). */
export function StageBadge({ stage }: { stage: LeadStage }) {
  return (
    <span className={cx('inline-flex shrink-0 items-center gap-1 rounded-sm px-2 py-0.5 text-caption font-semibold', STYLE[stage])}>
      {stage === 'WON' && <span aria-hidden className="text-success-600">✓</span>}
      {STAGE_LABEL[stage]}
    </span>
  )
}
