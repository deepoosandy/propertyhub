import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { MOCK_OTP } from '@/mocks/handlers'
import { properties } from '@/mocks/data'
import { propertyPath } from '@/shared/lib/format'
import { renderRoute } from '@/test/render'

const active = properties.find((p) => p.status === 'ACTIVE')!
const sold = properties.find((p) => p.status === 'SOLD')!

it('renders details and sends an enquiry with OTP', async () => {
  const user = userEvent.setup()
  renderRoute(propertyPath(active))
  expect(await screen.findByRole('heading', { level: 1, name: active.title })).toBeInTheDocument()

  await user.click(screen.getAllByRole('button', { name: 'Enquire' })[0]!)
  await user.type(screen.getByLabelText('Name'), 'Asha')
  await user.type(screen.getByLabelText('Mobile number'), '12345')
  await user.click(screen.getByRole('button', { name: 'Send enquiry' }))
  expect(await screen.findByText('Enter a valid 10-digit mobile number')).toBeInTheDocument()

  await user.clear(screen.getByLabelText('Mobile number'))
  await user.type(screen.getByLabelText('Mobile number'), '9876543210')
  await user.click(screen.getByRole('button', { name: 'Send enquiry' }))

  await user.type(await screen.findByLabelText('Digit 1'), '111111')
  await user.click(screen.getByRole('button', { name: 'Verify & send' }))
  expect(await screen.findByText(/That code is incorrect/)).toBeInTheDocument()

  await user.clear(screen.getByLabelText('Digit 1'))
  for (let i = 6; i >= 1; i--) await user.clear(screen.getByLabelText(`Digit ${i}`))
  await user.type(screen.getByLabelText('Digit 1'), MOCK_OTP)
  await user.click(screen.getByRole('button', { name: 'Verify & send' }))
  expect(await screen.findByText(/will contact you soon/)).toBeInTheDocument()
})

it('sends anonymous users to login when revealing contact', async () => {
  const { router } = renderRoute(propertyPath(active))
  await screen.findByRole('heading', { level: 1 })
  await userEvent.click(screen.getAllByRole('button', { name: /Call/ })[0]!)
  expect(await screen.findByRole('heading', { name: 'Login or sign up' })).toBeInTheDocument()
  expect(router.state.location.search).toBe(`?next=${encodeURIComponent(propertyPath(active))}`)
})

it('hides sold listings from the public (404, like the backend)', async () => {
  renderRoute(propertyPath(sold))
  expect(await screen.findByText('This listing is no longer available')).toBeInTheDocument()
})

it('disables contact for sold listings (as the poster or staff sees them)', async () => {
  server.use(http.get('*/properties/:publicId', () => HttpResponse.json(sold)))
  renderRoute(propertyPath(sold))
  expect(await screen.findByText('This property has been sold.')).toBeInTheDocument()
  for (const b of screen.getAllByRole('button', { name: 'Enquire' })) expect(b).toBeDisabled()
})

it('shows not-available for unknown listing', async () => {
  renderRoute('/lucknow/gomti-nagar/property/x-NOPE')
  expect(await screen.findByText('This listing is no longer available')).toBeInTheDocument()
})

it('shows the poster role alone when the API omits the name', async () => {
  server.use(http.get('*/properties/:publicId', () => HttpResponse.json({ ...active, poster: { type: 'OWNER' } })))
  renderRoute(propertyPath(active))
  await screen.findByRole('heading', { level: 1 })
  expect(screen.getAllByText('Owner', { selector: 'p' }).length).toBeGreaterThan(0)
  expect(screen.queryByText(/· Owner/)).not.toBeInTheDocument()
})
