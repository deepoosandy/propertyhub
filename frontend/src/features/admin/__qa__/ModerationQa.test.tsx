import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { properties } from '@/mocks/data'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const ADMIN = '9999900000'
const MODERATOR = '9999900001'

async function open(path: string, phone = ADMIN) {
  const user = userEvent.setup()
  const view = renderRoute(path)
  await loginAs(user, phone, 'Staff User')
  return { user, ...view }
}

const firstActive = () => properties.find((p) => p.status === 'ACTIVE')!

async function openSuspendDialog(user: ReturnType<typeof userEvent.setup>, title: string) {
  await user.click(await screen.findByRole('link', { name: new RegExp(title.replace(/[()]/g, '.')) }))
  await screen.findByRole('heading', { name: title, level: 1 })
  expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Suspend' }))
  return screen.findByRole('dialog', { name: 'Suspend listing' })
}

it('suspends a live listing only with a reason, then reinstates it', async () => {
  let sent: unknown[] = []
  server.events.on('request:start', async ({ request }) => {
    if (request.url.includes('/decision')) sent.push(await request.clone().json())
  })
  const target = firstActive()
  const { user } = await open('/admin/moderation?status=ACTIVE')
  const dialog = await openSuspendDialog(user, target.title!)
  await user.click(within(dialog).getByRole('button', { name: 'Suspend' }))
  expect(await within(dialog).findByText('Choose a reason', { selector: 'p' })).toBeInTheDocument()
  expect(sent).toEqual([])

  await user.selectOptions(within(dialog).getByLabelText('Reason'), 'PROHIBITED_CONTENT')
  await user.click(within(dialog).getByRole('button', { name: 'Suspend' }))
  expect(await screen.findByText(`Suspended: ${target.title}`)).toBeInTheDocument()
  expect(sent[0]).toMatchObject({ action: 'SUSPEND', reasonCode: 'PROHIBITED_CONTENT', version: 1 })
  expect(properties.find((p) => p.id === target.id)?.status).toBe('SUSPENDED')

  sent = []
  await user.selectOptions(screen.getByLabelText('Status'), 'SUSPENDED')
  await user.click(await screen.findByRole('link', { name: new RegExp(target.title!) }))
  await user.click(await screen.findByRole('button', { name: 'Reinstate' }))
  const re = await screen.findByRole('dialog', { name: 'Reinstate listing' })
  await user.click(within(re).getByRole('button', { name: 'Reinstate' }))
  expect(await screen.findByText(`Reinstated: ${target.title}`)).toBeInTheDocument()
  expect(sent[0]).toMatchObject({ action: 'REINSTATE' })
  expect(sent[0]).not.toHaveProperty('reasonCode')
})

it('caps the note at 1000 characters and shows the counter', async () => {
  const { user } = await open('/admin/moderation')
  await user.click(await screen.findByRole('link', { name: /Corner shop on Pahalwara/ }))
  await user.click(await screen.findByRole('button', { name: 'Reject' }))
  const dialog = await screen.findByRole('dialog', { name: 'Reject listing' })
  const note = within(dialog).getByLabelText('Note to the poster (optional)')
  await user.click(note)
  await user.paste('x'.repeat(1005))
  expect((note as HTMLTextAreaElement).value).toHaveLength(1000)
  expect(within(dialog).getByText('1000/1000')).toBeInTheDocument()
})

it('dialog: Escape (cancel) and the labelled Close button dismiss it without a decision', async () => {
  let decisions = 0
  server.events.on('request:start', ({ request }) => {
    if (request.url.includes('/decision')) decisions++
  })
  const { user } = await open('/admin/moderation')
  await user.click(await screen.findByRole('link', { name: /Corner shop on Pahalwara/ }))
  await user.click(await screen.findByRole('button', { name: 'Approve' }))
  const dialog = await screen.findByRole('dialog', { name: 'Approve listing' })
  expect(dialog).toHaveAttribute('open')
  fireEvent(dialog, new Event('cancel', { cancelable: true }))
  await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Approve listing' })).not.toBeInTheDocument())

  await user.click(screen.getByRole('button', { name: 'Reject' }))
  const reject = await screen.findByRole('dialog', { name: 'Reject listing' })
  expect(within(reject).getByLabelText('Reason')).toBeInTheDocument()
  await user.click(within(reject).getByRole('button', { name: 'Close' }))
  await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Reject listing' })).not.toBeInTheDocument())
  expect(decisions).toBe(0)
})

it('moderator nav has no Broker verification or Cities link and the routes are denied', async () => {
  const { router } = await open('/admin/moderation', MODERATOR)
  const nav = await screen.findByRole('navigation', { name: 'Admin' })
  expect(within(nav).getByRole('link', { name: 'Listing review' })).toBeInTheDocument()
  expect(within(nav).queryByRole('link', { name: 'Broker verification' })).not.toBeInTheDocument()
  expect(within(nav).queryByRole('link', { name: 'Cities' })).not.toBeInTheDocument()

  await router.navigate('/admin/cities')
  expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
})

it('admin nav shows all three sections', async () => {
  await open('/admin/moderation')
  const nav = await screen.findByRole('navigation', { name: 'Admin' })
  for (const name of ['Listing review', 'Broker verification', 'Cities']) {
    expect(within(nav).getByRole('link', { name })).toBeInTheDocument()
  }
})

it('pages the queue via the URL and keeps the city filter', async () => {
  const pages: string[] = []
  server.events.on('request:start', ({ request }) => {
    const u = new URL(request.url)
    if (u.pathname.endsWith('/admin/moderation/properties')) pages.push(u.search)
  })
  const { user, router } = await open('/admin/moderation?status=ACTIVE&city=lucknow')
  const pager = await screen.findByRole('navigation', { name: 'Pages' })
  expect(within(pager).getByText(/Page 1 of \d+/)).toBeInTheDocument()
  expect(within(pager).getByRole('button', { name: '← Previous' })).toBeDisabled()
  await user.click(within(pager).getByRole('button', { name: 'Next →' }))
  await waitFor(() => expect(router.state.location.search).toBe('?status=ACTIVE&city=lucknow&page=1'))
  expect(await screen.findByText(/Page 2 of \d+/)).toBeInTheDocument()
  await waitFor(() => expect(pages.at(-1)).toMatch(/city=lucknow/))
  expect(pages.at(-1)).toMatch(/page=1/)
  expect(pages.at(-1)).toMatch(/status=ACTIVE/)

  // Changing the city resets the page.
  await user.selectOptions(screen.getByLabelText('City'), 'balrampur')
  await waitFor(() => expect(router.state.location.search).toBe('?status=ACTIVE&city=balrampur'))
})

it('shows the empty state for an empty queue', async () => {
  await open('/admin/moderation?status=RENTED')
  expect(await screen.findByText('No listings')).toBeInTheDocument()
})
