import type { ComponentType, SVGProps } from 'react'
import { NavLink, Outlet, useMatch } from 'react-router'
import { hasRole, useAuth } from '@/features/auth'
import { CalendarIcon, cx, SunIcon, UserIcon, UsersIcon } from '@/shared/ui'
import { useDashboard } from '../api'
import { gateStatus } from '../gate'
import { CrmGate } from './CrmGate'

type Icon = ComponentType<SVGProps<SVGSVGElement>>
const RAIL: Array<{ to: string; label: string; icon: Icon; end?: boolean }> = [
  { to: '/crm', label: 'Today', icon: SunIcon, end: true },
  { to: '/crm/leads', label: 'Leads', icon: UsersIcon, end: true },
  { to: '/crm/visits', label: 'Visits', icon: CalendarIcon },
  { to: '/me/enquiries/received', label: 'Enquiries received', icon: UserIcon },
]

function BottomBar() {
  const item = (to: string, label: string, Icon: Icon, end?: boolean) => (
    <NavLink
      to={to}
      end={end}
      className={({ isActive }) => cx('flex h-14 flex-col items-center justify-center gap-0.5 text-caption', isActive ? 'text-primary-600' : 'text-ink-500')}
    >
      <Icon className="size-6" />
      {label}
    </NavLink>
  )
  return (
    <nav aria-label="CRM" className="fixed inset-x-0 bottom-0 z-20 grid grid-cols-5 items-end border-t border-line-200 bg-white pb-[env(safe-area-inset-bottom)] lg:hidden">
      {item('/crm', 'Today', SunIcon, true)}
      {item('/crm/leads', 'Leads', UsersIcon, true)}
      <NavLink
        to="/crm/leads/new"
        aria-label="Add lead"
        className="mx-auto mb-2 flex size-14 items-center justify-center rounded-full bg-gradient-to-br from-primary-600 to-primary-500 text-display font-bold text-white shadow-glow"
      >
        +
      </NavLink>
      {item('/crm/visits', 'Visits', CalendarIcon)}
      {item('/account', 'Me', UserIcon)}
    </nav>
  )
}

/** CRM shell: left rail on desktop, CRM bottom bar on phones (lead detail has its own contact bar). */
export function CrmLayout() {
  // Access probe: the API decides. Any 403 shows the gate instead of the CRM.
  const probe = useDashboard()
  const { user } = useAuth()
  const gate = gateStatus(probe.error, hasRole(user, 'BROKER'))
  const onLead = useMatch('/crm/leads/:id')
  const onLeadDetail = !!onLead && onLead.params.id !== 'new'
  return (
    <div className="mx-auto flex max-w-7xl lg:gap-6 lg:px-6">
      <nav aria-label="CRM" className="sticky top-14 hidden h-[calc(100dvh-3.5rem)] w-60 shrink-0 flex-col gap-1 py-6 lg:flex">
        {RAIL.map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) =>
              cx('flex h-11 items-center gap-3 rounded-md px-3 text-meta font-semibold', isActive ? 'bg-primary-50 text-primary-700' : 'text-ink-700 hover:bg-primary-50/60')
            }
          >
            <Icon className="size-5" /> {label}
          </NavLink>
        ))}
        <NavLink to="/crm/leads/new" className="mt-4 flex h-11 items-center justify-center rounded-md bg-gradient-to-br from-primary-600 to-primary-500 text-meta font-semibold text-white">
          + Add lead
        </NavLink>
      </nav>
      <div className={cx('min-w-0 flex-1 pb-24 lg:pb-8', onLeadDetail && 'pb-28')}>
        {gate ? <CrmGate status={gate} /> : <Outlet />}
      </div>
      {!onLeadDetail && !gate && <BottomBar />}
    </div>
  )
}
