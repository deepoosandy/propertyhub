import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, EmptyState, ErrorState, Skeleton } from '@/shared/ui'
import { useMarkAllRead, useNotifications, useUnreadCount } from './api'
import { NotificationList } from './NotificationList'

export function NotificationsPage() {
  useDocumentTitle('Notifications')
  const list = useNotifications(true)
  const count = useUnreadCount(true).data?.count ?? 0
  const markAll = useMarkAllRead()
  const items = list.data?.pages.flatMap((p) => p.items ?? []) ?? []
  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-4 py-6">
      <div className="flex items-center justify-between px-4">
        <h1 className="text-display font-bold text-ink-900">Notifications</h1>
        <Button variant="ghost" disabled={!count} loading={markAll.isPending} onClick={() => markAll.mutate()}>Mark all read</Button>
      </div>
      {list.isPending ? (
        <div className="flex flex-col gap-2 px-4" aria-busy>{[0, 1, 2].map((i) => <Skeleton key={i} className="h-16 w-full" />)}</div>
      ) : list.isError && !list.data ? (
        <ErrorState message={errorMessage(list.error)} onRetry={() => void list.refetch()} />
      ) : items.length === 0 ? (
        <EmptyState title="No notifications yet" hint="Enquiries, reminders and updates show up here." />
      ) : (
        <div className="bg-white md:rounded-lg md:border md:border-line-200">
          <NotificationList items={items} />
          {list.hasNextPage && (
            <div className="flex justify-center p-3">
              <Button variant="secondary" loading={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>Load more</Button>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
