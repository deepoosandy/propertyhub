import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { seedMockUser } from '@/mocks/auth'
import { server } from '@/mocks/node'
import type { BrokerProfile, UserProfile } from '@/shared/api/types'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'

afterEach(() => server.events.removeAllListeners())

const PHONE = '9876543210'
const section = () => screen.findByRole('region', { name: 'Broker profile' })
const seed = (profile?: BrokerProfile, extra: Partial<UserProfile> = {}) =>
  seedMockUser({ id: 'mock-user-3210', phone: '+919876543210', fullName: 'Asha Verma', roles: profile ? ['USER', 'BROKER'] : ['USER'], brokerProfile: profile, ...extra })
const countPuts = () => {
  const c = { n: 0 }
  server.events.on('request:start', ({ request }) => { if (request.method === 'PUT' && request.url.endsWith('/me/broker-profile')) c.n += 1 })
  return c
}

it('PENDING: shows review copy, Edit (secondary), #broker does not open the form, save skips confirm', async () => {
  seed({ agencyName: 'Verma Realty', operatingCities: ['lucknow', 'balrampur'], reraNumber: 'UPRERA123', verificationStatus: 'PENDING' })
  const puts = countPuts()
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginNamed(user, PHONE)
  await section()
  await act(() => router.navigate('/'))
  await act(() => router.navigate('/account#broker'))
  const box = await section()
  expect(within(box).getByText('Under review')).toBeInTheDocument()
  expect(within(box).getByText(/We'll let you know when an admin has checked your profile/)).toBeInTheDocument()
  expect(within(box).getByText('Lucknow · Balrampur')).toBeInTheDocument()
  expect(within(box).getByText('RERA UPRERA123')).toBeInTheDocument()
  expect(within(box).queryByLabelText('Agency name')).not.toBeInTheDocument()
  await user.click(within(box).getByRole('button', { name: 'Edit broker profile' }))
  expect(within(box).getByRole('button', { name: 'Cancel' })).toBeInTheDocument()
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  expect(await within(box).findByRole('status')).toHaveTextContent("Broker profile saved. It's under review now.")
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(puts.n).toBe(1)
})

it('UNVERIFIED: Not verified badge, Complete broker profile, #broker opens form, confirm then PENDING', async () => {
  seed({ agencyName: 'Verma Realty', operatingCities: ['lucknow'], verificationStatus: 'UNVERIFIED' })
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginNamed(user, PHONE)
  let box = await section()
  expect(within(box).getByText('Not verified')).toBeInTheDocument()
  expect(within(box).getByRole('button', { name: 'Complete broker profile' })).toBeInTheDocument()
  await act(() => router.navigate('/'))
  await act(() => router.navigate('/account#broker'))
  box = await section()
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  await user.click(within(await screen.findByRole('dialog', { name: 'Apply as a broker?' })).getByRole('button', { name: 'Yes, apply' }))
  expect(await within(box).findByText('Under review')).toBeInTheDocument()
})

it('No profile + #broker: form opens, preferred city preselected, no Cancel; limits and counter', async () => {
  seed(undefined, { preferredCity: 'balrampur' })
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginNamed(user, PHONE)
  await section()
  await act(() => router.navigate('/'))
  await act(() => router.navigate('/account#broker'))
  const box = await section()
  await waitFor(() => expect(within(box).getByRole('button', { name: 'Balrampur' })).toHaveAttribute('aria-pressed', 'true'))
  expect(within(box).getByRole('button', { name: 'Lucknow' })).toHaveAttribute('aria-pressed', 'false')
  expect(within(box).queryByRole('button', { name: 'Cancel' })).not.toBeInTheDocument()
  expect(within(box).getByLabelText('Agency name')).toHaveAttribute('maxLength', '150')
  expect(within(box).getByLabelText('RERA number')).toHaveAttribute('maxLength', '50')
  expect(within(box).getByLabelText('Office address')).toHaveAttribute('maxLength', '300')
  expect(within(box).getByLabelText('About you')).toHaveAttribute('maxLength', '1000')
  expect(within(box).getByText('0/1000')).toBeInTheDocument()
  // Negative years rejected client-side.
  await user.type(within(box).getByLabelText('Years of experience'), '-1')
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  expect(await within(box).findByText('Enter whole years, like 5')).toBeInTheDocument()
  // Deselecting the only city -> required error.
  await user.click(within(box).getByRole('button', { name: 'Balrampur' }))
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  expect(await within(box).findByText('Pick at least one city.')).toBeInTheDocument()
})

it('keyboard: chip toggles with Space, confirm via Enter, then CRM gate shows pending without reload', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginAs(user)
  const box = await section()
  await user.click(within(box).getByRole('button', { name: 'Become a broker' }))
  const chip = await within(box).findByRole('button', { name: 'Lucknow' })
  chip.focus()
  await user.keyboard(' ')
  expect(chip).toHaveAttribute('aria-pressed', 'true')
  within(box).getByLabelText('Agency name').focus()
  await user.keyboard('{Enter}')
  const yes = within(await screen.findByRole('dialog', { name: 'Apply as a broker?' })).getByRole('button', { name: 'Yes, apply' })
  yes.focus()
  await user.keyboard('{Enter}')
  expect(await within(box).findByText('Under review')).toBeInTheDocument()
  await act(() => router.navigate('/crm'))
  await waitFor(() => expect(screen.getAllByRole('heading').map((h) => h.textContent)).toContain('Your verification is under review'), { timeout: 3000 })
})

it('VALIDATION_FAILED on an unmapped field falls back to the form alert', async () => {
  server.use(http.put('*/me/broker-profile', () => HttpResponse.json(
    { type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED', errors: [{ field: 'somethingElse', code: 'NOT_BLANK' }] }, { status: 400 })))
  seed({ operatingCities: ['lucknow'], verificationStatus: 'VERIFIED' })
  const user = userEvent.setup()
  renderRoute('/account')
  await loginNamed(user, PHONE)
  const box = await section()
  await user.click(within(box).getByRole('button', { name: 'Edit broker profile' }))
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  expect(await within(box).findByRole('alert')).not.toBeEmptyDOMElement()
})
