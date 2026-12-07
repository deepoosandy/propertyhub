import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { mockPlan, replaceMockPlan } from '@/mocks/plans'
import { server } from '@/mocks/node'
import type { PlanUpdate } from '@/shared/api/types'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

async function openAsAdmin() {
  const user = userEvent.setup()
  renderRoute('/admin/plans')
  await loginAs(user, '9999900000', 'Admin User')
  await screen.findByRole('heading', { level: 1, name: 'Plans' })
  return user
}

it('edits a plan: rupees to paise and Unlimited sent as an absent limit', async () => {
  const sent: PlanUpdate[] = []
  server.events.on('request:start', async ({ request }) => {
    if (request.method === 'PUT' && request.url.includes('/admin/plans/')) sent.push((await request.clone().json()) as PlanUpdate)
  })
  const user = await openAsAdmin()
  expect(screen.getByRole('link', { name: 'Plans' })).toHaveAttribute('href', '/admin/plans')
  await user.click(await screen.findByRole('button', { name: 'Edit Starter' }))
  const form = await screen.findByRole('form', { name: 'Edit Starter' })
  const price = within(form).getByLabelText('Price per month (₹, excl. GST)')
  await user.clear(price)
  await user.type(price, '199.50')
  const leads = within(form).getByLabelText('Open leads')
  expect(leads).toHaveValue('50')
  await user.click(within(form).getByRole('checkbox', { name: 'Open leads unlimited' }))
  expect(leads).toBeDisabled()
  await user.click(within(form).getByRole('switch', { name: 'SMS reminders' }))
  await user.click(within(form).getByRole('button', { name: 'Save plan' }))
  expect(await screen.findByText('Plan saved.')).toBeInTheDocument()
  server.events.removeAllListeners()

  expect(sent).toHaveLength(1)
  expect(sent[0]).toMatchObject({ name: 'Starter', pricePaise: 19950, maxActiveListings: 5, maxOperatingCities: 1, smsReminders: true, version: 0 })
  expect(sent[0]).not.toHaveProperty('maxOpenLeads')
  expect(mockPlan('BROKER_STARTER')).not.toHaveProperty('maxOpenLeads')
  expect(screen.getByRole('button', { name: 'Edit Starter' })).toHaveTextContent('₹200/mo') // 199.50 shown rounded to the rupee
})

it('reloads the plan with a message on a version conflict', async () => {
  const user = await openAsAdmin()
  await user.click(await screen.findByRole('button', { name: 'Edit Pro' }))
  // Someone else saves first.
  const pro = mockPlan('BROKER_PRO')!
  replaceMockPlan({ ...pro, name: 'Pro Plus', version: pro.version + 1 })
  const form = await screen.findByRole('form', { name: 'Edit Pro' })
  await user.clear(within(form).getByLabelText('Name'))
  await user.type(within(form).getByLabelText('Name'), 'Pro 2')
  await user.click(within(form).getByRole('button', { name: 'Save plan' }))
  expect(await screen.findByText(/Someone else changed this plan/)).toBeInTheDocument()
  const fresh = await screen.findByRole('form', { name: 'Edit Pro Plus' })
  await waitFor(() => expect(within(fresh).getByLabelText('Name')).toHaveValue('Pro Plus'))
})

it('validates limits: a number or Unlimited', async () => {
  const user = await openAsAdmin()
  await user.click(await screen.findByRole('button', { name: 'Edit Pro' }))
  const form = await screen.findByRole('form', { name: 'Edit Pro' })
  await user.click(within(form).getByRole('checkbox', { name: 'Open leads unlimited' }))
  await user.click(within(form).getByRole('button', { name: 'Save plan' }))
  expect(await within(form).findByText('Enter a whole number or tick Unlimited')).toBeInTheDocument()
})

it('is ADMIN only: a moderator sees no Plans link and no access', async () => {
  const user = userEvent.setup()
  renderRoute('/admin/plans')
  await loginAs(user, '9999900001', 'Mod User')
  expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Plans' })).not.toBeInTheDocument()
})

it('shows the API error when plans fail to load', async () => {
  server.use(http.get('*/admin/plans', () => HttpResponse.json({ status: 500 }, { status: 500 })))
  await openAsAdmin()
  expect(await screen.findByRole('button', { name: /retry/i })).toBeInTheDocument()
})

it('caps the price at ₹10,00,000', async () => {
  const user = await openAsAdmin()
  await user.click(await screen.findByRole('button', { name: 'Edit Pro' }))
  const form = await screen.findByRole('form', { name: 'Edit Pro' })
  const price = within(form).getByLabelText('Price per month (₹, excl. GST)')
  await user.clear(price)
  await user.type(price, '1000001')
  await user.click(within(form).getByRole('button', { name: 'Save plan' }))
  expect(await within(form).findByText('Price can be at most ₹10,00,000')).toBeInTheDocument()
})
