import { useLocation, useNavigate } from 'react-router'
import { loginPath, useAuth } from '@/features/auth'
import { errorMessage } from '@/shared/lib/errors'
import { cx, HeartIcon } from '@/shared/ui'
import { SHORTLIST_ERRORS, useToggleShortlist } from './api'

interface Props {
  id: string
  saved: boolean
  /** `overlay` = round icon on a photo; `inline` = labelled button. */
  variant?: 'overlay' | 'inline'
  className?: string
}

/** Save/unsave a listing. Anonymous users are sent to login and come back here. */
export function ShortlistButton({ id, saved, variant = 'overlay', className }: Props) {
  const { status } = useAuth()
  const navigate = useNavigate()
  const { pathname, search } = useLocation()
  const toggle = useToggleShortlist()
  const on = toggle.isPending ? !!toggle.variables?.save : saved

  const onClick = () => {
    if (status !== 'authenticated') {
      navigate(loginPath(pathname + search))
      return
    }
    toggle.mutate({ id, save: !saved })
  }

  return (
    <span className={cx('inline-flex flex-col items-end', className)}>
      <button
        type="button"
        aria-pressed={on}
        aria-label={on ? 'Remove from saved' : 'Save property'}
        disabled={toggle.isPending}
        onClick={onClick}
        className={cx(
          'inline-flex items-center justify-center gap-2 transition',
          variant === 'overlay'
            ? 'size-11 rounded-full bg-white/90 shadow-card backdrop-blur hover:bg-white'
            : 'h-11 rounded-md border-[1.5px] border-primary-600 bg-white px-4 text-meta font-semibold text-primary-600 hover:bg-primary-50',
        )}
      >
        <HeartIcon className={cx('size-6', on ? 'fill-accent-500 text-accent-700' : 'text-ink-700')} />
        {variant === 'inline' && (on ? 'Saved' : 'Save')}
      </button>
      {toggle.isError && (
        <span role="alert" className="mt-1 max-w-56 rounded-sm bg-white px-2 py-1 text-caption text-danger-600 shadow-card">
          {errorMessage(toggle.error, SHORTLIST_ERRORS)}
        </span>
      )}
    </span>
  )
}
