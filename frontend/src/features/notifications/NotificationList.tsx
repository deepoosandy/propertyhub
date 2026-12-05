import { useNavigate } from 'react-router'
import { hasRole, useAuth } from '@/features/auth'
import type { Notification } from '@/shared/api/types'
import { formatAgo } from '@/shared/lib/format'
import { cx } from '@/shared/ui'
import { useMarkRead } from './api'
import { targetPath } from './targets'

/** Items: tapping marks read (fire-and-forget) and deep-links by target. */
export function NotificationList({ items, onNavigate }: { items: Notification[]; onNavigate?: () => void }) {
  const navigate = useNavigate()
  const markRead = useMarkRead()
  const { user } = useAuth()
  const crm = hasRole(user, 'BROKER') && user?.brokerProfile?.verificationStatus === 'VERIFIED'
  return (
    <ul className="flex flex-col">
      {items.map((n) => {
        const to = targetPath(n.target, crm)
        return (
          <li key={n.id}>
            <button
              type="button"
              onClick={() => {
                if (!n.read) markRead.mutate(n.id)
                onNavigate?.()
                if (to) navigate(to)
              }}
              className={cx('flex w-full flex-col items-start gap-0.5 border-b border-line-200 px-4 py-3 text-left hover:bg-primary-50', !n.read && 'bg-primary-50/60')}
            >
              <span className="flex w-full items-center justify-between gap-2">
                <span className={cx('text-meta text-ink-900', !n.read && 'font-semibold')}>
                  {!n.read && <span className="sr-only">Unread: </span>}
                  {n.title}
                </span>
                {!n.read && <span aria-hidden className="size-2 shrink-0 rounded-full bg-primary-600" />}
              </span>
              {n.body && <span className="text-meta text-ink-700">{n.body}</span>}
              <time dateTime={n.createdAt} className="text-caption text-ink-500">{formatAgo(n.createdAt)}</time>
            </button>
          </li>
        )
      })}
    </ul>
  )
}
