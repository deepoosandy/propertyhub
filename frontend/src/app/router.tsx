import { createBrowserRouter, Navigate, Outlet, type RouteObject } from 'react-router'
import { RequireAuth, RequireRole } from '@/features/auth'
import { HomePage } from '@/features/home'
import { Layout } from './Layout'
import { NotFound } from './NotFound'

// Route-level code splitting: only Home ships in the entry chunk.
const searchPage = () => import('@/features/search').then((m) => ({ Component: m.SearchPage }))
// app/ is the bootstrap layer: it may deep-import a page to keep it out of the entry chunk.
const loginPage = () => import('@/features/auth/components/LoginPage').then((m) => ({ Component: m.LoginPage }))
const accountPage = () => import('@/features/account').then((m) => ({ Component: m.AccountPage }))
const postPage = () => import('@/features/listings').then((m) => ({ Component: m.PostPropertyPage }))
const myListingsPage = () => import('@/features/listings').then((m) => ({ Component: m.MyListingsPage }))
const adminCitiesPage = () => import('@/features/admin').then((m) => ({ Component: m.AdminCitiesPage }))
const shortlistPage = () => import('@/features/listings').then((m) => ({ Component: m.ShortlistPage }))
const moderationPage = () => import('@/features/admin').then((m) => ({ Component: m.ModerationQueuePage }))
const reviewPage = () => import('@/features/admin').then((m) => ({ Component: m.ReviewPage }))
const brokersPage = () => import('@/features/admin').then((m) => ({ Component: m.BrokerQueuePage }))
const detailsPage = () => import('@/features/listings').then((m) => ({ Component: m.PropertyDetailsPage }))

export const routes: RouteObject[] = [
  {
    element: <Layout />,
    children: [
      { index: true, element: <HomePage /> },
      // Static paths rank above `:city`, so these never collide with a city slug.
      { path: 'login', lazy: loginPage },
      // Handles the anonymous state itself (login prompt), so it is outside RequireAuth.
      { path: 'shortlist', lazy: shortlistPage },
      {
        element: (
          <RequireAuth>
            <Outlet />
          </RequireAuth>
        ),
        children: [
          { path: 'account', lazy: accountPage },
          { path: 'account/listings', lazy: myListingsPage },
          { path: 'post-property', lazy: postPage },
          { path: 'post-property/:id', lazy: postPage },
          {
            element: (
              <RequireRole role="ADMIN">
                <Outlet />
              </RequireRole>
            ),
            children: [
              { path: 'admin/cities', lazy: adminCitiesPage },
              { path: 'admin/brokers', lazy: brokersPage },
            ],
          },
          {
            element: (
              <RequireRole role={['MODERATOR', 'ADMIN']}>
                <Outlet />
              </RequireRole>
            ),
            children: [
              { path: 'admin', element: <Navigate to="/admin/moderation" replace /> },
              { path: 'admin/moderation', lazy: moderationPage },
              { path: 'admin/moderation/:id', lazy: reviewPage },
            ],
          },
        ],
      },
      { path: ':city', lazy: searchPage },
      { path: ':city/search', lazy: searchPage },
      { path: ':city/:locality/property/:slugId', lazy: detailsPage },
      { path: '*', element: <NotFound /> },
    ],
  },
]

export const createRouter = () => createBrowserRouter(routes)
