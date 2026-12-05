import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { properties } from '@/mocks/data'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const ADMIN = '9999900000'
const MODERATOR = '9999900001'

async function openQueue(phone = ADMIN) {
  const user = userEvent.setup()
  const view = renderRoute('/admin/moderation')
  await loginAs(user, phone, 'Staff User')
  await screen.findByRole('heading', { name: 'Listing review' })
  return { user, ...view }
}

async function openListing(user: ReturnType<typeof userEvent.setup>, title: string) {
  await user.click(await screen.findByRole('link', { name: new RegExp(title) }))
  return screen.findByRole('heading', { name: title, level: 1 })
}

it('lists the pending queue and approves a listing with its version', async () => {
  let sent: unknown
  server.events.on('request:start', async ({ request }) => {
    if (request.url.includes('/decision')) sent = await request.clone().json()
  })
  const { user } = await openQueue(MODERATOR)
  expect(await screen.findByText('3 listings')).toBeInTheDocument()
  await openListing(user, '2 BHK apartment near Jankipuram park')
  expect(screen.getByRole('heading', { name: /Photos \(\d+\)/ })).toBeInTheDocument()
  expect(screen.getByText('Posted by')).toBeInTheDocument()

  await user.click(screen.getByRole('button', { name: 'Approve' }))
  const dialog = await screen.findByRole('dialog', { name: 'Approve listing' })
  await user.click(within(dialog).getByRole('button', { name: 'Approve' }))

  expect(await screen.findByText('Approved: 2 BHK apartment near Jankipuram park')).toBeInTheDocument()
  expect(sent).toEqual({ action: 'APPROVE', version: 1 })
  expect(await screen.findByText('2 listings')).toBeInTheDocument()
  expect(properties.find((p) => p.title === '2 BHK apartment near Jankipuram park')?.status).toBe('ACTIVE')
})

it('requires a reason to reject, then sends reason and note', async () => {
  const { user } = await openQueue()
  await openListing(user, 'Corner shop on Pahalwara main road')
  await user.click(screen.getByRole('button', { name: 'Reject' }))
  const dialog = await screen.findByRole('dialog', { name: 'Reject listing' })
  await user.click(within(dialog).getByRole('button', { name: 'Reject' }))
  expect(await within(dialog).findByText('Choose a reason', { selector: 'p' })).toBeInTheDocument()

  await user.selectOptions(within(dialog).getByLabelText('Reason'), 'MISLEADING_PRICE')
  await user.type(within(dialog).getByLabelText('Note to the poster (optional)'), 'Price looks like a typo.')
  await user.click(within(dialog).getByRole('button', { name: 'Reject' }))
  expect(await screen.findByText('Rejected: Corner shop on Pahalwara main road')).toBeInTheDocument()
  const rejected = properties.find((p) => p.title === 'Corner shop on Pahalwara main road')
  expect(rejected).toMatchObject({ status: 'REJECTED', rejectionReason: 'MISLEADING_PRICE', rejectionNote: 'Price looks like a typo.' })
})

it('shows the self-moderation error for a listing the admin posted', async () => {
  const { user } = await openQueue()
  await openListing(user, 'Admin test flat in Hazratganj for sale')
  await user.click(screen.getByRole('button', { name: 'Approve' }))
  const dialog = await screen.findByRole('dialog', { name: 'Approve listing' })
  await user.click(within(dialog).getByRole('button', { name: 'Approve' }))
  expect(await within(dialog).findByRole('alert')).toHaveTextContent("You can't review your own listing or profile.")
})

it('offers a reload on 409 VERSION_CONFLICT', async () => {
  server.use(
    http.post('*/admin/moderation/properties/:id/decision', () =>
      HttpResponse.json({ type: 'about:blank', title: 'Conflict', status: 409, code: 'VERSION_CONFLICT' }, { status: 409 }),
    ),
  )
  const { user } = await openQueue()
  await openListing(user, '2 BHK apartment near Jankipuram park')
  await user.click(screen.getByRole('button', { name: 'Approve' }))
  const dialog = await screen.findByRole('dialog', { name: 'Approve listing' })
  await user.click(within(dialog).getByRole('button', { name: 'Approve' }))
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('This listing changed since you opened it.')
  await user.click(within(dialog).getByRole('button', { name: 'Reload listing' }))
  await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Approve listing' })).not.toBeInTheDocument())
})

it('filters the queue by status and city via the URL; suspended listings can be reinstated', async () => {
  const { user, router } = await openQueue()
  await user.selectOptions(screen.getByLabelText('City'), 'balrampur')
  await waitFor(() => expect(router.state.location.search).toBe('?city=balrampur'))
  expect(await screen.findByText('1 listing')).toBeInTheDocument()

  await user.selectOptions(screen.getByLabelText('City'), '')
  await user.selectOptions(screen.getByLabelText('Status'), 'SUSPENDED')
  await waitFor(() => expect(router.state.location.search).toBe('?status=SUSPENDED'))
  await openListing(user, 'Builder floor near Jankipuram crossing')
  expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Reinstate' }))
  const dialog = await screen.findByRole('dialog', { name: 'Reinstate listing' })
  expect(within(dialog).queryByLabelText('Reason')).not.toBeInTheDocument()
  await user.click(within(dialog).getByRole('button', { name: 'Reinstate' }))
  expect(await screen.findByText('Reinstated: Builder floor near Jankipuram crossing')).toBeInTheDocument()
  // It was PAUSED before the suspension, so it goes back to PAUSED (not ACTIVE).
  expect(properties.find((p) => p.title === 'Builder floor near Jankipuram crossing')?.status).toBe('PAUSED')
})
