import type { ReactNode } from 'react'
import type { Role } from '@/shared/api/types'
import { EmptyState } from '@/shared/ui'
import { useAuth } from '../AuthContext'
import { hasRole } from '../hasRole'

/** Use inside <RequireAuth>. Renders a 403 message when the signed-in user lacks the role. */
export function RequireRole({ role, children }: { role: Role; children: ReactNode }) {
  const { user } = useAuth()
  if (!hasRole(user, role)) {
    return <EmptyState title="You don't have access to this page" hint="Ask an administrator if you think this is a mistake." />
  }
  return <>{children}</>
}
