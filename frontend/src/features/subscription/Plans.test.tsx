import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { mockPlan, replaceMockPlan, setMockLaunchOffer } from '@/mocks/plans'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'

const BROKER = '9999900002'
const card = (name: string) => screen.findByRole('article', { name: new RegExp(`^${name}`) })

it('shows owner plans with GST note and disabled paid items', async () => {
  renderRoute('/pricing')
  expect(await screen.findByRole('heading', { level: 1, name: 'Plans & pricing' })).toBeInTheDocument()
  const free = await card('Free')
  expect(within(free).getByRole('link', { name: 'Post property free' })).toHaveAttribute('href', '/post-property')
  expect(within(free).getByText('1 active listing')).toBeInTheDocument()
  const extra = await card('Extra listing')
  expect(extra).toHaveTextContent('₹299 per listing')
  expect(extra).toHaveTextContent('+ 18% GST')
  expect(within(extra).getByRole('button', { name: 'Coming soon' })).toBeDisabled()
  expect(await card('Featured boost')).toHaveTextContent('Lasts 15 days')
})

it('shows broker plans with computed quarterly and yearly prices and the launch offer', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/pricing')
  await user.click(await screen.findByRole('tab', { name: 'Brokers' }))
  expect(router.state.location.search).toBe('?for=broker')
  expect(screen.getByText('Verified brokers get Pro free during launch')).toBeInTheDocument()
  const pro = await card('Pro')
  expect(pro).toHaveTextContent('₹999 / month')
  expect(pro).toHaveTextContent('₹2,697 / quarter · save 10%')
  expect(pro).toHaveTextContent('₹9,590 / year · save 20%')
  expect(pro).toHaveTextContent('CRM with unlimited open leads')
  expect(within(pro).getByRole('button', { name: 'Coming soon' })).toBeDisabled()
  const business = await card('Business')
  expect(business).toHaveTextContent('₹23,990 / year · save 20%')
  expect(business).toHaveTextContent('All cities')
  const starter = await card('Starter')
  expect(starter).not.toHaveTextContent('GST')
  expect(starter).toHaveTextContent('CRM with 50 open leads')
})

it('shows an error state with retry when plans fail to load', async () => {
  server.use(http.get('*/plans', () => HttpResponse.json({ status: 500 }, { status: 500 })))
  renderRoute('/pricing')
  expect(await screen.findByRole('button', { name: /retry/i })).toBeInTheDocument()
})

it('shows an owner their plan and listing usage on the account page', async () => {
  const user = userEvent.setup()
  renderRoute('/account')
  await loginAs(user)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText('Free', { selector: 'p' })).toBeInTheDocument()
  expect(within(plan).getByRole('progressbar', { name: 'Active listings' })).toHaveAttribute('aria-valuemax', '1')
  expect(within(plan).queryByText('Open leads')).not.toBeInTheDocument()
  expect(within(plan).getByRole('link', { name: 'See plans and prices' })).toHaveAttribute('href', '/pricing')
})

it('shows a verified broker the launch offer with unlimited open leads', async () => {
  const user = userEvent.setup()
  renderRoute('/account')
  await loginNamed(user, BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText('Pro')).toBeInTheDocument()
  expect(within(plan).getByText('Launch offer')).toBeInTheDocument()
  // No public launch date yet → no endsAt.
  expect(within(plan).queryByText(/Free until/)).not.toBeInTheDocument()
  expect(within(plan).getByText(/^\d+ · Unlimited$/)).toBeInTheDocument()
  expect(within(plan).getByRole('progressbar', { name: 'Active listings' })).toHaveAttribute('aria-valuemax', '25')
  expect(within(plan).queryByRole('progressbar', { name: 'Open leads' })).not.toBeInTheDocument()
})

it('explains the open lead limit with a pricing link when adding a lead', async () => {
  const pro = mockPlan('BROKER_PRO')!
  replaceMockPlan({ ...pro, maxOpenLeads: 1 })
  const user = userEvent.setup()
  renderRoute('/crm/leads/new')
  await loginNamed(user, BROKER)
  await user.type(await screen.findByLabelText('Name'), 'Kiran Rao')
  await user.type(screen.getByLabelText('Mobile number'), '9000011111')
  await user.selectOptions(screen.getByLabelText('City'), await screen.findByRole('option', { name: 'Lucknow' }))
  await user.click(screen.getByRole('button', { name: 'Save lead' }))
  const alert = await screen.findByText(/Your plan allows 1 open leads/)
  expect(alert).toHaveTextContent('Your plan allows 1 open leads. Close or archive some, or upgrade.')
  expect(within(alert).getByRole('link', { name: 'See plans' })).toHaveAttribute('href', '/pricing?for=broker')
})

it('shows the launch offer end date once the public launch date is set', async () => {
  setMockLaunchOffer(true, '2027-03-31T18:29:59Z')
  const user = userEvent.setup()
  renderRoute('/account')
  await loginNamed(user, BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText('Free until 31 Mar 2027')).toBeInTheDocument()
})

it('puts a verified broker on Starter with a lead bar when the launch offer is off', async () => {
  setMockLaunchOffer(false)
  const user = userEvent.setup()
  renderRoute('/account')
  await loginNamed(user, BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(plan).findByText('Starter')).toBeInTheDocument()
  expect(within(plan).getByText('Free', { selector: 'span' })).toBeInTheDocument()
  expect(within(plan).getByRole('progressbar', { name: 'Open leads' })).toHaveAttribute('aria-valuemax', '50')
})

it('refreshes My plan usage after adding a lead', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginNamed(user, BROKER)
  const plan = await screen.findByRole('region', { name: 'My plan' })
  const before = Number((await within(plan).findByText(/· Unlimited$/)).textContent!.split(' ')[0])
  await act(() => router.navigate('/crm/leads/new'))
  await screen.findByRole('heading', { level: 1, name: 'Add lead' })
  await user.type(await screen.findByLabelText('Name'), 'Kiran Rao')
  await user.type(screen.getByLabelText('Mobile number'), '9000011111')
  await user.selectOptions(screen.getByLabelText('City'), await screen.findByRole('option', { name: 'Lucknow' }))
  await user.click(screen.getByRole('button', { name: '2' }))
  await user.click(screen.getByRole('button', { name: 'Save lead' }))
  await screen.findByRole('heading', { level: 1, name: 'Kiran Rao' })
  await act(() => router.navigate('/account'))
  const after = await screen.findByRole('region', { name: 'My plan' })
  expect(await within(after).findByText(`${before + 1} · Unlimited`)).toBeInTheDocument()
})

it('wires the pricing tabs to their panel', async () => {
  renderRoute('/pricing')
  const tab = await screen.findByRole('tab', { name: 'Owners' })
  const panel = screen.getByRole('tabpanel', { name: 'Owners' })
  expect(tab).toHaveAttribute('aria-controls', panel.id)
})
