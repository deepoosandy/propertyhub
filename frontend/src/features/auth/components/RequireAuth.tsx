import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router'
import { Skeleton } from '@/shared/ui'
import { useAuth } from '../AuthContext'
import { loginPath } from '../paths'

export function RequireAuth({ children }: { children: ReactNode }) {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') {
    return (
      <div className="mx-auto flex max-w-xl flex-col gap-3 p-6" aria-busy>
        <Skeleton className="h-8 w-48" />
        <Skeleton className="h-24 w-full" />
      </div>
    )
  }
  if (status === 'anonymous') return <Navigate to={loginPath(location.pathname + location.search + location.hash)} replace />
  return <>{children}</>
}
