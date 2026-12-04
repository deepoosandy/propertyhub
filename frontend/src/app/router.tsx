import { createBrowserRouter, Outlet, type RouteObject } from 'react-router'
import { RequireAuth, RequireRole } from '@/features/auth'
import { HomePage } from '@/features/home'
import { ComingSoon } from './ComingSoon'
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
const detailsPage = () => import('@/features/listings').then((m) => ({ Component: m.PropertyDetailsPage }))

export const routes: RouteObject[] = [
  {
    element: <Layout />,
    children: [
      { index: true, element: <HomePage /> },
      // Static paths rank above `:city`, so these never collide with a city slug.
      { path: 'login', lazy: loginPage },
      { path: 'shortlist', element: <ComingSoon title="Saved properties" hint="Properties you save will appear here." /> },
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
            children: [{ path: 'admin/cities', lazy: adminCitiesPage }],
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
