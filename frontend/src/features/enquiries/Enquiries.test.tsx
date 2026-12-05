import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router'
import { Providers } from '@/app/providers'
import { createQueryClient } from '@/app/queryClient'
import { MOCK_OTP } from '@/mocks/auth'
import { properties } from '@/mocks/data'
import { server } from '@/mocks/node'
import { ApiError } from '@/shared/api/http'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'
import { EnquirySheet } from './components/EnquirySheet'
import { enquiryError } from './errors'

const active = properties.find((p) => p.status === 'ACTIVE')!

function renderSheet() {
  render(
    <Providers client={createQueryClient()}>
      <MemoryRouter>
        <EnquirySheet open onClose={() => undefined} publicId={active.id!} />
      </MemoryRouter>
    </Providers>,
  )
}

async function sendWithOtp(user: ReturnType<typeof userEvent.setup>) {
  await user.type(await screen.findByLabelText('Name'), 'Asha')
  await user.type(screen.getByLabelText('Mobile number'), '9811122233')
  await user.click(screen.getByRole('button', { name: 'Send enquiry' }))
  await user.type(await screen.findByLabelText('Digit 1'), MOCK_OTP)
  await user.click(screen.getByRole('button', { name: 'Verify & send' }))
}

const problem = (status: number, code: string, headers?: Record<string, string>) =>
  server.use(http.post('*/properties/:id/enquiries', () => HttpResponse.json({ type: 'about:blank', title: code, status, code }, { status, headers })))

it.each([
  [400, 'OWN_LISTING_ENQUIRY', "This is your own listing, so you can't enquire about it."],
  [400, 'PHONE_NOT_VERIFIED', /no verified mobile number/],
  [429, 'RATE_LIMITED', 'Too many enquiries from this number right now. Please try again later.'],
  [400, 'OTP_EXPIRED', /This code has expired/],
])('shows copy for %s %s', async (status, code, text) => {
  problem(status, code)
  const user = userEvent.setup()
  renderSheet()
  await sendWithOtp(user)
  expect(await screen.findByText(text)).toBeInTheDocument()
})

it('shows ENQUIRY_TOO_SOON with hours left', async () => {
  problem(429, 'ENQUIRY_TOO_SOON', { 'Retry-After': '7200' })
  const user = userEvent.setup()
  renderSheet()
  await sendWithOtp(user)
  expect(await screen.findByText('You already enquired about this property today. You can send another in about 2 hours.')).toBeInTheDocument()
})

it('formats Retry-After', () => {
  expect(enquiryError(new ApiError(429, { type: 'x', title: 'x', status: 429, code: 'ENQUIRY_TOO_SOON' }, 1800))).toMatch(/in about an hour/)
  expect(enquiryError(new ApiError(429, { type: 'x', title: 'x', status: 429, code: 'ENQUIRY_TOO_SOON' }))).toMatch(/another later/)
})

it('the mock answers a repeat enquiry with 429 ENQUIRY_TOO_SOON', async () => {
  const user = userEvent.setup()
  renderSheet()
  await sendWithOtp(user)
  await screen.findByText(/will contact you soon/)
  await user.click(screen.getByRole('button', { name: 'Close' }))
  await sendWithOtp(user)
  expect(await screen.findByText(/You already enquired about this property today/)).toBeInTheDocument()
})

it('lists received enquiries with the buyer phone and the lead link for brokers', async () => {
  const user = userEvent.setup()
  renderRoute('/me/enquiries/received')
  await loginNamed(user, '9999900002')
  const card = await screen.findByRole('article', { name: 'Rahul Srivastava' })
  expect(within(card).getByText('+91 98765 43210')).toBeInTheDocument()
  expect(within(card).getByRole('link', { name: 'Open lead ›' }).getAttribute('href')).toMatch(/^\/crm\/leads\/01JMOCKLEAD/)
  expect(within(card).getByRole('link', { name: 'Call Rahul Srivastava' })).toHaveAttribute('href', 'tel:+919876543210')
  expect(screen.getByRole('link', { name: 'Manage these in your CRM ›' })).toBeInTheDocument()
})

it('shows owners their received enquiries without CRM links, and the sent tab', async () => {
  const user = userEvent.setup()
  renderRoute('/me/enquiries/received')
  await loginAs(user)
  const card = await screen.findByRole('article', { name: 'Rahul Srivastava' })
  expect(within(card).getByText('Expired')).toBeInTheDocument()
  expect(within(card).queryByRole('link', { name: 'Open lead ›' })).not.toBeInTheDocument()
  expect(screen.getByText('Tapped Call on your listing')).toBeInTheDocument()
  await user.click(screen.getByRole('tab', { name: 'Sent' }))
  expect((await screen.findAllByText(/You enquired/)).length).toBeGreaterThan(0)
  expect(screen.getAllByRole('link', { name: 'View property' }).length).toBeGreaterThan(0)
})
