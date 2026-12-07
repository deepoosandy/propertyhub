import { NavLink } from 'react-router'
import { hasRole, useAuth } from '@/features/auth'
import { cx } from '@/shared/ui'

/** Admin area sub-navigation; links follow the caller's roles (broker verification, cities and plans: ADMIN only). */
export function AdminNav() {
  const { user } = useAuth()
  const admin = hasRole(user, 'ADMIN')
  const links = [
    { to: '/admin/moderation', label: 'Listing review' },
    ...(admin ? [{ to: '/admin/brokers', label: 'Broker verification' }, { to: '/admin/cities', label: 'Cities' }, { to: '/admin/plans', label: 'Plans' }] : []),
  ]
  return (
    <nav aria-label="Admin" className="-mx-4 flex gap-1 overflow-x-auto border-b border-line-200 px-4 [scrollbar-width:none]">
      {links.map((l) => (
        <NavLink
          key={l.to}
          to={l.to}
          className={({ isActive }) =>
            cx(
              'flex h-11 items-center border-b-2 px-3 text-meta font-semibold whitespace-nowrap',
              isActive ? 'border-primary-600 text-primary-600' : 'border-transparent text-ink-700 hover:text-primary-600',
            )
          }
        >
          {l.label}
        </NavLink>
      ))}
    </nav>
  )
}
