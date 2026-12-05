import type { ReactNode } from 'react'
import type { Role } from '@/shared/api/types'
import { EmptyState } from '@/shared/ui'
import { useAuth } from '../AuthContext'
import { hasRole } from '../hasRole'

/** Use inside <RequireAuth>. Renders a 403 message unless the signed-in user has one of the roles. */
export function RequireRole({ role, children }: { role: Role | Role[]; children: ReactNode }) {
  const { user } = useAuth()
  const roles = Array.isArray(role) ? role : [role]
  if (!roles.some((r) => hasRole(user, r))) {
    return <EmptyState title="You don't have access to this page" hint="Ask an administrator if you think this is a mistake." />
  }
  return <>{children}</>
}
