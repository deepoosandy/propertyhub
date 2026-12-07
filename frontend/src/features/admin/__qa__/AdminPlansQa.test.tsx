import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { mockPlan } from '@/mocks/plans'
import { server } from '@/mocks/node'
import type { PlanUpdate } from '@/shared/api/types'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

async function editPlan(name: string) {
  const user = userEvent.setup()
  renderRoute('/admin/plans')
  await loginAs(user, '9999900000', 'Admin User')
  await user.click(await screen.findByRole('button', { name: `Edit ${name}` }))
  const form = await screen.findByRole('form', { name: `Edit ${name}` })
  const set = async (label: string, value: string) => {
    const input = within(form).getByLabelText(label)
    await user.clear(input)
    if (value) await user.type(input, value)
  }
  const save = () => user.click(within(form).getByRole('button', { name: 'Save plan' }))
  return { user, form, set, save }
}

function capturePuts() {
  const sent: PlanUpdate[] = []
  server.events.on('request:start', async ({ request }) => {
    if (request.method === 'PUT' && request.url.includes('/admin/plans/')) sent.push((await request.clone().json()) as PlanUpdate)
  })
  return sent
}

it('rejects discounts above 90 and negative or malformed numbers without calling the API', async () => {
  const sent = capturePuts()
  const { form, set, save } = await editPlan('Pro')
  await set('Quarterly discount %', '95')
  await set('Yearly discount %', '-5')
  await set('Price per month (₹, excl. GST)', '-1')
  await set('Featured listings a month', '1.5')
  await save()
  expect(await within(form).findAllByText('Enter 0 to 90')).toHaveLength(2)
  expect(within(form).getByText('Enter a price in rupees, e.g. 999')).toBeInTheDocument()
  expect(within(form).getByText('Enter a whole number')).toBeInTheDocument()
  await set('Price per month (₹, excl. GST)', '1.005')
  await save()
  expect(within(form).getByText('Enter a price in rupees, e.g. 999')).toBeInTheDocument()
  expect(sent).toEqual([])
})

it('converts paise decimals exactly, disables an Unlimited field and sends the new version on the next save', async () => {
  const sent = capturePuts()
  const { user, form, set, save } = await editPlan('Featured boost')
  expect(within(form).getByLabelText('Price per purchase (₹, excl. GST)')).toHaveValue('199')
  await set('Price per purchase (₹, excl. GST)', '0.29')
  const listings = within(form).getByRole('checkbox', { name: 'Active listings unlimited' })
  expect(listings).toBeChecked()
  expect(within(form).getByLabelText('Active listings')).toBeDisabled()
  await save()
  await screen.findByText('Plan saved.')
  expect(sent[0]).toMatchObject({ pricePaise: 29, version: 0 })
  expect(sent[0]).not.toHaveProperty('maxActiveListings')
  const again = await screen.findByRole('form', { name: 'Edit Featured boost' })
  await user.click(within(again).getByRole('button', { name: 'Save plan' }))
  await waitFor(() => expect(sent).toHaveLength(2))
  expect(sent[1]!.version).toBe(1)
  await waitFor(() => expect(mockPlan('OWNER_FEATURED')!.version).toBe(2))
})

it('explains PLAN_NOT_FOUND and server VALIDATION_FAILED', async () => {
  const { form, save } = await editPlan('Starter')
  server.use(http.put('*/admin/plans/:code', () => HttpResponse.json({ type: 'about:blank', title: 'x', status: 404, code: 'PLAN_NOT_FOUND' }, { status: 404 })))
  await save()
  expect(await within(form).findByRole('alert')).toHaveTextContent('This plan no longer exists.')
  server.use(
    http.put('*/admin/plans/:code', () =>
      HttpResponse.json(
        { type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED', errors: [{ field: 'yearlyDiscountPct', code: 'RANGE', message: 'must be 0-90' }] },
        { status: 400 },
      ),
    ),
  )
  await save()
  await waitFor(() => expect(within(form).getByRole('alert')).not.toHaveTextContent('This plan no longer exists.'))
  expect(within(form).getByRole('alert').textContent).toMatch(/Yearly discount/)
})

it('blocks an owner (non-admin) from /admin/plans', async () => {
  const user = userEvent.setup()
  renderRoute('/admin/plans')
  await loginAs(user)
  expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
})
