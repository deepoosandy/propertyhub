import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MOCK_OTP } from '@/mocks/auth'
import { properties } from '@/mocks/data'
import { propertyPath } from '@/shared/lib/format'
import { renderRoute } from '@/test/render'

const listing = properties.find((p) => p.status === 'ACTIVE')!

async function login(user: ReturnType<typeof userEvent.setup>, phone = '9876543210', name = 'Asha Verma') {
  await user.type(await screen.findByLabelText('Mobile number'), phone)
  await user.click(screen.getByRole('button', { name: 'Get OTP' }))
  await user.type(await screen.findByLabelText('Digit 1'), MOCK_OTP)
  await user.click(screen.getByRole('button', { name: 'Verify & continue' }))
  await user.type(await screen.findByLabelText('Your name'), name)
  await user.click(screen.getByRole('button', { name: 'Continue' }))
}

it('logs in with OTP, asks for a name once, and returns to the requested page', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute(`/login?next=${encodeURIComponent('/account')}`)

  await user.type(await screen.findByLabelText('Mobile number'), '12')
  await user.click(screen.getByRole('button', { name: 'Get OTP' }))
  expect(await screen.findByText('Enter a valid 10-digit mobile number')).toBeInTheDocument()
  await user.clear(screen.getByLabelText('Mobile number'))

  await user.type(screen.getByLabelText('Mobile number'), '9876543210')
  await user.click(screen.getByRole('button', { name: 'Get OTP' }))
  await user.type(await screen.findByLabelText('Digit 1'), '000000')
  await user.click(screen.getByRole('button', { name: 'Verify & continue' }))
  expect(await screen.findByText(/That code is incorrect/)).toBeInTheDocument()

  for (let i = 6; i >= 1; i--) await user.clear(screen.getByLabelText(`Digit ${i}`))
  await user.type(screen.getByLabelText('Digit 1'), MOCK_OTP)
  await user.click(screen.getByRole('button', { name: 'Verify & continue' }))
  await user.type(await screen.findByLabelText('Your name'), 'Asha Verma')
  await user.click(screen.getByRole('button', { name: 'Continue' }))

  await waitFor(() => expect(router.state.location.pathname).toBe('/account'))
  expect(await screen.findByRole('heading', { name: 'Asha Verma' })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'My account' })).toBeInTheDocument()
})

it('rejects open redirects in ?next', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/login?next=//evil.example')
  await login(user)
  await waitFor(() => expect(router.state.location.pathname).toBe('/'))
})

it('protects /account and logs out', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  expect(await screen.findByRole('heading', { name: 'Login or sign up' })).toBeInTheDocument()
  await login(user)
  await user.click(await screen.findByRole('button', { name: 'Log out' }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/'))
  expect(await screen.findByRole('link', { name: 'Login' })).toBeInTheDocument()
})

it('signed-in users can reveal contact and enquire without OTP', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute(`/login?next=${encodeURIComponent(propertyPath(listing))}`)
  await login(user, '9123456780', 'Ravi')
  await waitFor(() => expect(router.state.location.pathname).toBe(propertyPath(listing)))

  await user.click((await screen.findAllByRole('button', { name: 'Enquire' }))[0]!)
  expect(screen.getByLabelText('Name')).toHaveValue('Ravi')
  expect(screen.getByLabelText('Mobile number')).toHaveValue('9123456780')
  await user.click(screen.getByRole('button', { name: 'Send enquiry' }))
  expect(await screen.findByText(/will contact you soon/)).toBeInTheDocument()
})
