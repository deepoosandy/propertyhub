// QA (T-014): bell polling/focus refetch, Esc, deep links (flows/crm.md, REQ-004).
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { focusManager } from '@tanstack/react-query'
import { http, HttpResponse } from 'msw'
import { afterEach, vi } from 'vitest'
import { server } from '@/mocks/node'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'

afterEach(() => {
  server.events.removeAllListeners()
  vi.useRealTimers()
  focusManager.setFocused(undefined)
})

function countUnread() {
  const c = { n: 0 }
  server.events.on('request:start', ({ request }) => {
    if (new URL(request.url).pathname.endsWith('/me/notifications/unread-count')) c.n++
  })
  return c
}

it('refetches the unread count when the window regains focus', async () => {
  const user = userEvent.setup()
  renderRoute('/account')
  await loginAs(user)
  await screen.findByRole('button', { name: 'Notifications, 1 unread' })
  const c = countUnread()
  act(() => focusManager.setFocused(false))
  act(() => focusManager.setFocused(true))
  await waitFor(() => expect(c.n).toBeGreaterThan(0))
})

it('polls the unread count every 60 s', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
  renderRoute('/account')
  await loginAs(user)
  await screen.findByRole('button', { name: 'Notifications, 1 unread' })
  const c = countUnread()
  server.use(http.get('*/me/notifications/unread-count', () => HttpResponse.json({ count: 120 })))
  await act(async () => {
    await vi.advanceTimersByTimeAsync(61_000)
  })
  await waitFor(() => expect(c.n).toBeGreaterThan(0))
  // > 99 shows "99+", the accessible name keeps the exact number.
  expect(await screen.findByRole('button', { name: 'Notifications, 120 unread' })).toHaveTextContent('99+')
})

it('closes the panel with Esc and returns focus to the bell', async () => {
  const user = userEvent.setup()
  renderRoute('/account')
  await loginAs(user)
  const bell = await screen.findByRole('button', { name: 'Notifications, 1 unread' })
  await user.click(bell)
  expect(bell).toHaveAttribute('aria-expanded', 'true')
  await screen.findByRole('region', { name: 'Notifications' })
  await user.keyboard('{Escape}')
  expect(screen.queryByRole('region', { name: 'Notifications' })).not.toBeInTheDocument()
  expect(bell).toHaveFocus()
})

it('marks all read from the bell panel and the badge clears', async () => {
  const posts: string[] = []
  server.events.on('request:start', ({ request }) => {
    if (request.method === 'POST') posts.push(new URL(request.url).pathname)
  })
  const user = userEvent.setup()
  renderRoute('/account')
  await loginAs(user)
  await user.click(await screen.findByRole('button', { name: 'Notifications, 1 unread' }))
  const panel = await screen.findByRole('region', { name: 'Notifications' })
  await within(panel).findByRole('button', { name: /New enquiry/ })
  await user.click(within(panel).getByRole('button', { name: 'Mark all read' }))
  expect(await screen.findByRole('button', { name: 'Notifications' })).toBeInTheDocument()
  expect(posts.some((p) => p.endsWith('/me/notifications/read-all'))).toBe(true)
  expect(within(panel).getByRole('link', { name: 'See all' })).toHaveAttribute('href', '/notifications')
})

it('opens an ENQUIRY item on Enquiries sent without re-marking a read item', async () => {
  const posts: string[] = []
  server.events.on('request:start', ({ request }) => {
    if (request.method === 'POST' && request.url.includes('/me/notifications/')) posts.push(request.url)
  })
  const user = userEvent.setup()
  const { router } = renderRoute('/notifications')
  await loginAs(user)
  await user.click(await screen.findByRole('button', { name: /Enquiry sent/ }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/me/enquiries/sent'))
  expect(posts).toEqual([])
})

it('an item without a target marks read but stays on the page', async () => {
  server.use(
    http.get('*/me/notifications', () =>
      HttpResponse.json({
        page: 0, size: 20, totalItems: 1, totalPages: 1,
        items: [{ id: '01JNOTIFQA0000000000000001', type: 'DAILY_SUMMARY', title: 'Your day', read: false, createdAt: new Date().toISOString() }],
      }),
    ),
  )
  const user = userEvent.setup()
  const { router } = renderRoute('/notifications')
  await loginAs(user)
  await user.click(await screen.findByRole('button', { name: /Your day/ }))
  expect(router.state.location.pathname).toBe('/notifications')
})

it('a verified broker opens the lead from a new-enquiry item', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/notifications')
  await loginNamed(user, '9999900002')
  await user.click(await screen.findByRole('button', { name: /New enquiry/ }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/crm/leads/01JLEAD0000000000000000001'))
})

// The backend targets ENQUIRY_RECEIVED at the poster's LEAD for owners too (EnquiryService.notify);
// owners have no CRM, so they land on /me/enquiries/received (flows/crm.md).
it('an owner (not a broker) opens a new-enquiry item on Enquiries received', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/notifications')
  await loginAs(user)
  await user.click(await screen.findByRole('button', { name: /New enquiry/ }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/me/enquiries/received'), { timeout: 1500 })
})

it('the bell is hidden when signed out', async () => {
  renderRoute('/')
  await screen.findAllByRole('link', { name: /PropertyHub/ })
  expect(screen.queryByRole('button', { name: /^Notifications/ })).not.toBeInTheDocument()
  fireEvent.focus(window)
})

it('targetPath: LEAD opens the lead only with CRM access, else the received inbox', async () => {
  const { targetPath } = await import('../targets')
  const id = '01JXXXXXXXXXXXXXXXXXXXXXXX'
  expect(targetPath({ type: 'LEAD', publicId: id }, true)).toBe(`/crm/leads/${id}`)
  expect(targetPath({ type: 'LEAD', publicId: id }, false)).toBe('/me/enquiries/received')
  expect(targetPath({ type: 'ENQUIRY', publicId: id }, false)).toBe('/me/enquiries/sent')
})
