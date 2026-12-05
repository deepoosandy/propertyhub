import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { http } from '@/shared/api/http'
import type { NotificationPage, NotificationUnreadCount } from '@/shared/api/types'

/** Bell badge: polls every 60 s while the tab is visible, and refetches on focus. */
export function useUnreadCount(enabled: boolean) {
  return useQuery({
    queryKey: ['me', 'notifications', 'unread-count'],
    queryFn: ({ signal }) => http<NotificationUnreadCount>('/me/notifications/unread-count', { signal }),
    enabled,
    staleTime: 0,
    refetchInterval: 60_000,
    refetchIntervalInBackground: false,
    refetchOnWindowFocus: true,
  })
}

export function useNotifications(enabled: boolean, size = 20) {
  return useInfiniteQuery({
    queryKey: ['me', 'notifications', 'list', size],
    queryFn: ({ signal, pageParam }) => http<NotificationPage>('/me/notifications', { query: { page: pageParam, size }, signal }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    enabled,
    staleTime: 0,
  })
}

export function useMarkRead() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: string) => http<void>(`/me/notifications/${encodeURIComponent(id)}/read`, { method: 'POST' }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['me', 'notifications'] }),
  })
}

export function useMarkAllRead() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => http<void>('/me/notifications/read-all', { method: 'POST' }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['me', 'notifications'] }),
  })
}
