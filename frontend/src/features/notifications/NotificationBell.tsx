import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { useAuth } from '@/features/auth'
import { errorMessage } from '@/shared/lib/errors'
import { BellIcon, Button, Skeleton } from '@/shared/ui'
import { useMarkAllRead, useNotifications, useUnreadCount } from './api'
import { NotificationList } from './NotificationList'

/** Header bell with unread badge and a dropdown of the latest items (Esc / outside click closes). */
export function NotificationBell() {
  const { status } = useAuth()
  const signedIn = status === 'authenticated'
  const [open, setOpen] = useState(false)
  const count = useUnreadCount(signedIn).data?.count ?? 0
  const list = useNotifications(signedIn && open, 10)
  const markAll = useMarkAllRead()
  const root = useRef<HTMLDivElement>(null)
  const button = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    const onDown = (e: MouseEvent) => !root.current?.contains(e.target as Node) && setOpen(false)
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false)
        button.current?.focus()
      }
    }
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  if (!signedIn) return null
  const items = list.data?.pages.flatMap((p) => p.items ?? []) ?? []
  const label = count ? `Notifications, ${count} unread` : 'Notifications'

  return (
    <div ref={root} className="relative">
      <button
        ref={button}
        type="button"
        aria-label={label}
        aria-expanded={open}
        aria-controls="notification-panel"
        onClick={() => setOpen((o) => !o)}
        className="relative flex size-11 items-center justify-center rounded-full text-ink-700 hover:bg-primary-50 hover:text-primary-600"
      >
        <BellIcon className="size-6" />
        {count > 0 && (
          <span aria-hidden className="absolute top-1 right-1 min-w-5 rounded-full bg-accent-500 px-1 text-center text-caption font-bold text-ink-900">
            {count > 99 ? '99+' : count}
          </span>
        )}
      </button>
      {open && (
        <div
          id="notification-panel"
          role="region"
          aria-label="Notifications"
          className="fixed inset-x-0 top-14 z-30 max-h-[70dvh] overflow-y-auto border-b border-line-200 bg-white shadow-sheet md:absolute md:top-12 md:right-0 md:left-auto md:w-96 md:rounded-lg md:border"
        >
          <div className="flex items-center justify-between px-4 py-2">
            <h2 className="text-title font-semibold text-ink-900">Notifications</h2>
            <Button variant="ghost" disabled={!count} loading={markAll.isPending} onClick={() => markAll.mutate()}>Mark all read</Button>
          </div>
          {list.isPending ? (
            <div className="flex flex-col gap-2 p-4"><Skeleton className="h-12 w-full" /><Skeleton className="h-12 w-full" /></div>
          ) : list.isError ? (
            <p role="alert" className="p-4 text-meta text-danger-600">{errorMessage(list.error)}</p>
          ) : items.length === 0 ? (
            <p className="p-4 text-center text-meta text-ink-500">You're all caught up.</p>
          ) : (
            <NotificationList items={items} onNavigate={() => setOpen(false)} />
          )}
          <Link to="/notifications" onClick={() => setOpen(false)} className="flex h-11 items-center justify-center border-t border-line-200 text-meta font-semibold text-primary-600">
            See all
          </Link>
        </div>
      )}
    </div>
  )
}
