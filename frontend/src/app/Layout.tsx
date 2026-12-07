import type { ComponentType, SVGProps } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigation, useSearchParams } from 'react-router'
import { hasRole, useAuth } from '@/features/auth'
// Bootstrap layer: deep import keeps the listings pages out of the entry chunk (only this hook is needed).
import { useShortlistCount } from '@/features/listings/shortlist/api'
// Deep import keeps the notifications page out of the entry chunk (bootstrap layer).
import { NotificationBell } from '@/features/notifications/NotificationBell'
import type { PropertyType, TransactionType } from '@/shared/api/types'
import { categoryQuery, detectCategory } from '@/shared/lib/searchCategories'
import { cx, HeartIcon, HomeIcon, PlusIcon, SearchIcon, UserIcon } from '@/shared/ui'
import { useCurrentCity } from './useCurrentCity'
import { APP_NAME } from '@/shared/config/brand'
import brandMark from '@/assets/brand/mark.png'
import brandWordmark from '@/assets/brand/wordmark.png'

type Icon = ComponentType<SVGProps<SVGSVGElement>>

function HeaderNav({ city }: { city: string | undefined }) {
  const { pathname } = useLocation()
  const [params] = useSearchParams()
  const onSearch = !!city && (pathname === `/${city}` || pathname === `/${city}/search`)
  const category = onSearch
    ? detectCategory({
        transactionType: (params.get('transactionType') ?? undefined) as TransactionType | undefined,
        propertyTypes: (params.get('propertyTypes')?.split(',').filter(Boolean) ?? []) as PropertyType[],
      })
    : undefined

  const link = (label: string, to: string, active: boolean) => (
    <Link
      key={label}
      to={to}
      aria-current={active ? 'page' : undefined}
      className={cx('flex h-14 items-center border-b-2 px-3 text-meta font-semibold', active ? 'border-primary-600 text-primary-600' : 'border-transparent text-ink-700 hover:text-primary-600')}
    >
      {label}
    </Link>
  )

  return (
    <nav aria-label="Main" className="hidden items-center md:flex">
      {city && link('Buy', `/${city}/search?${categoryQuery('BUY')}`, category === 'BUY')}
      {city && link('Rent', `/${city}/search?${categoryQuery('RENT')}`, category === 'RENT')}
      {city && link('Commercial', `/${city}/search?${categoryQuery('COMMERCIAL')}`, category === 'COMMERCIAL')}
      {link('Sell', '/post-property', pathname === '/post-property')}
      {link('Pricing', '/pricing', pathname === '/pricing')}
    </nav>
  )
}

function CountBadge({ count, className }: { count: number | undefined; className?: string }) {
  if (!count) return null
  return (
    <span aria-hidden className={cx('min-w-5 rounded-full bg-accent-500 px-1.5 text-center text-caption font-bold text-ink-900', className)}>
      {count > 99 ? '99+' : count}
    </span>
  )
}

function BottomTabs({ city }: { city: string | undefined }) {
  const saved = useShortlistCount()
  const tabs: Array<{ to: string; label: string; icon: Icon; end?: boolean }> = [
    { to: '/', label: 'Home', icon: HomeIcon, end: true },
    { to: city ? `/${city}/search` : '/', label: 'Search', icon: SearchIcon },
    { to: '/shortlist', label: 'Saved', icon: HeartIcon },
    { to: '/post-property', label: 'Post', icon: PlusIcon },
    { to: '/account', label: 'Me', icon: UserIcon },
  ]
  return (
    <nav
      aria-label="Main"
      className="fixed inset-x-0 bottom-0 z-20 grid grid-cols-5 border-t border-line-200 bg-white pb-[env(safe-area-inset-bottom)] md:hidden"
    >
      {tabs.map(({ to, label, icon: Icon, end }) => (
        <NavLink
          key={label}
          to={to}
          end={end}
          aria-label={to === '/shortlist' && saved ? `${label}, ${saved}` : undefined}
          className={({ isActive }) =>
            cx('flex h-14 flex-col items-center justify-center gap-0.5 text-caption', isActive ? 'text-primary-600' : 'text-ink-500')
          }
        >
          <span className="relative">
            <Icon className="size-6" />
            {to === '/shortlist' && <CountBadge count={saved} className="absolute -top-1 left-4" />}
          </span>
          {label}
        </NavLink>
      ))}
    </nav>
  )
}

function AccountButton() {
  const { status, user } = useAuth()
  const { pathname, search } = useLocation()
  if (status === 'loading') return <span className="size-11" aria-hidden />
  if (status === 'authenticated') {
    const name = user?.fullName?.trim() || 'Account'
    return (
      <Link
        to="/account"
        aria-label="My account"
        className="flex h-11 items-center gap-2 rounded-full border border-line-200 bg-white py-1 pr-1 pl-3 transition hover:border-primary-500 hover:shadow-md md:pr-3 md:pl-1"
      >
        <span className="order-2 hidden max-w-32 truncate text-meta font-semibold text-ink-900 md:inline md:order-2">{name}</span>
        <span className="order-1 flex size-9 items-center justify-center rounded-full bg-gradient-to-br from-primary-600 to-primary-500 text-meta font-bold text-white">
          {name.slice(0, 1).toUpperCase()}
        </span>
      </Link>
    )
  }
  const next = pathname === '/login' ? '' : `?next=${encodeURIComponent(pathname + search)}`
  return (
    <Link
      to={`/login${next}`}
      className="inline-flex h-11 items-center rounded-md bg-gradient-to-br from-primary-600 to-primary-500 px-4 text-meta font-semibold text-white shadow-md shadow-primary-600/25 transition hover:-translate-y-px hover:shadow-glow active:scale-[0.97]"
    >
      Login
    </Link>
  )
}

function SavedLink() {
  const saved = useShortlistCount()
  return (
    <Link
      to="/shortlist"
      aria-label={saved ? `Saved properties, ${saved}` : 'Saved properties'}
      className="hidden h-11 items-center gap-1 px-2 text-meta font-semibold text-ink-700 hover:text-primary-600 md:flex">
      <HeartIcon className="size-5" /> Saved
      <CountBadge count={saved} />
    </Link>
  )
}

function CrmLink() {
  const { user } = useAuth()
  const { pathname } = useLocation()
  if (!hasRole(user, 'BROKER')) return null
  const active = pathname === '/crm' || pathname.startsWith('/crm/')
  return (
    <Link
      to="/crm"
      aria-current={active ? 'page' : undefined}
      className={cx('flex h-11 items-center px-2 text-meta font-semibold hover:text-primary-600', active ? 'text-primary-600' : 'text-ink-700')}
    >
      CRM
    </Link>
  )
}

function AdminLink() {
  const { user } = useAuth()
  if (!hasRole(user, 'ADMIN') && !hasRole(user, 'MODERATOR')) return null
  return (
    <Link to="/admin/moderation" className="flex h-11 items-center px-2 text-meta font-semibold text-ink-700 hover:text-primary-600">
      Admin
    </Link>
  )
}

export function Layout() {
  const nav = useNavigation()
  const { pathname } = useLocation()
  const city = useCurrentCity()
  // Details pages have their own sticky contact bar, so the tab bar is hidden there.
  // The CRM area has its own bottom bar.
  const showTabs = !pathname.includes('/property/') && pathname !== '/crm' && !pathname.startsWith('/crm/')

  return (
    <div className="min-h-dvh">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:z-50 focus:bg-white focus:p-2">
        Skip to content
      </a>
      <header className="sticky top-0 z-20 border-b border-line-200 bg-white">
        <div className="mx-auto flex h-14 max-w-7xl items-center justify-between gap-4 px-4 lg:px-6">
          <div className="flex items-center gap-4">
            <Link to="/" className="flex shrink-0 items-center gap-1.5" aria-label={`${APP_NAME} home`}>
              <img src={brandMark} alt="" width={32} height={32} className="h-8 w-8" />
              <img src={brandWordmark} alt={APP_NAME} width={144} height={24} className="h-6 w-auto" />
            </Link>
            <HeaderNav city={city} />
          </div>
          <div className="flex items-center gap-2">
            <Link
              to="/post-property"
              className="hidden h-11 items-center gap-2 rounded-md border border-primary-600 px-4 text-meta font-semibold text-primary-600 hover:bg-primary-50 md:inline-flex"
            >
              Post property <span className="rounded-sm bg-accent-500 px-1.5 text-caption text-ink-900">FREE</span>
            </Link>
            <SavedLink />
            <CrmLink />
            <AdminLink />
            <NotificationBell />
            <AccountButton />
          </div>
        </div>
      </header>
      {nav.state === 'loading' && <div className="fixed top-14 left-0 z-30 h-0.5 w-full animate-pulse bg-primary-600" />}
      <main id="main" className={cx(showTabs && 'pb-16 md:pb-0')}>
        <Outlet />
      </main>
      {showTabs && <BottomTabs city={city} />}
    </div>
  )
}
