// QA (T-014): inbox paging, buyerPhone visibility, enquiry form error codes (flows/crm.md, screens/enquiry-inbox.md).
import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach } from 'vitest'
import { MOCK_OTP } from '@/mocks/auth'
import { properties, toSummary } from '@/mocks/data'
import { server } from '@/mocks/node'
import { ApiError } from '@/shared/api/http'
import { propertyPath } from '@/shared/lib/format'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'
import { enquiryError } from '../errors'

const active = properties.find((p) => p.status === 'ACTIVE')!

afterEach(() => server.events.removeAllListeners())

const enquiry = (i: number) => ({
  id: `01JQAENQ${String(i).padStart(18, '0')}`,
  buyerName: `Buyer ${i}`,
  buyerPhone: `+9198${String(i).padStart(8, '0')}`,
  message: `Message ${i}`,
  channel: 'FORM',
  property: toSummary(active),
  createdAt: new Date(Date.now() - i * 60_000).toISOString(),
})

function pagedInbox(box: 'received' | 'sent', total: number, seen: string[]) {
  const all = Array.from({ length: total }, (_, i) => enquiry(i + 1))
  server.use(
    http.get(`*/me/enquiries/${box}`, ({ request }) => {
      const sp = new URL(request.url).searchParams
      const page = Number(sp.get('page') ?? 0)
      const size = Number(sp.get('size') ?? 20)
      seen.push(`${page}/${size}`)
      return HttpResponse.json({ page, size, totalItems: total, totalPages: Math.ceil(total / size), items: all.slice(page * size, page * size + size) })
    }),
  )
}

it('pages the received inbox 20 at a time with Load more', async () => {
  const seen: string[] = []
  pagedInbox('received', 25, seen)
  const user = userEvent.setup()
  renderRoute('/me/enquiries/received')
  await loginAs(user)
  expect(await screen.findByText('25 enquiries')).toBeInTheDocument()
  expect(screen.getAllByRole('article')).toHaveLength(20)
  await user.click(screen.getByRole('button', { name: 'Load more' }))
  expect(await screen.findByRole('article', { name: 'Buyer 25' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument()
  expect(seen).toEqual(['0/20', '1/20'])
})

it('offers an inline Retry when loading more fails', async () => {
  const seen: string[] = []
  pagedInbox('received', 25, seen)
  const user = userEvent.setup()
  renderRoute('/me/enquiries/received')
  await loginAs(user)
  await screen.findByText('25 enquiries')
  server.use(http.get('*/me/enquiries/received', () => HttpResponse.json({ type: 'about:blank', title: 'x', status: 500 }, { status: 500 })))
  await user.click(screen.getByRole('button', { name: 'Load more' }))
  expect(await screen.findByRole('alert')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
  expect(screen.getAllByRole('article')).toHaveLength(20)
})

it('never shows a buyer phone on sent enquiries, even if the API sent one', async () => {
  const seen: string[] = []
  pagedInbox('sent', 2, seen)
  const user = userEvent.setup()
  renderRoute('/me/enquiries/sent')
  await loginAs(user)
  const cards = await screen.findAllByRole('article')
  expect(cards).toHaveLength(2)
  for (const c of cards) {
    expect(within(c).queryByText(/\+91/)).not.toBeInTheDocument()
    expect(within(c).queryByRole('link', { name: /^Call / })).not.toBeInTheDocument()
  }
})

it('shows received cards with WhatsApp prefilled to wa.me/91…', async () => {
  const seen: string[] = []
  pagedInbox('received', 1, seen)
  const user = userEvent.setup()
  renderRoute('/me/enquiries/received')
  await loginAs(user)
  const card = await screen.findByRole('article', { name: 'Buyer 1' })
  expect(within(card).getByText('+91 98000 00001')).toBeInTheDocument()
  expect(within(card).getByRole('link', { name: 'WhatsApp Buyer 1' }).getAttribute('href')).toMatch(/^https:\/\/wa\.me\/919800000001\?text=/)
  expect(screen.getByText('1 enquiry')).toBeInTheDocument()
})

it('shows the empty states for both tabs', async () => {
  server.use(http.get('*/me/enquiries/*', () => HttpResponse.json({ page: 0, size: 20, totalItems: 0, totalPages: 0, items: [] })))
  const user = userEvent.setup()
  renderRoute('/me/enquiries/received')
  await loginAs(user)
  expect(await screen.findByText('No enquiries yet')).toBeInTheDocument()
  await user.click(screen.getByRole('tab', { name: 'Sent' }))
  expect(await screen.findByText("You haven't enquired about any property yet.")).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Search properties' })).toBeInTheDocument()
})

it('formats Retry-After as rounded-up hours', () => {
  const tooSoon = (s?: number) => enquiryError(new ApiError(429, { type: 'x', title: 'x', status: 429, code: 'ENQUIRY_TOO_SOON' }, s))
  expect(tooSoon(3600)).toMatch(/in about an hour\.$/)
  expect(tooSoon(3601)).toMatch(/in about 2 hours\.$/)
  expect(tooSoon(23 * 3600 + 1)).toMatch(/in about 24 hours\.$/)
  expect(tooSoon(60)).toMatch(/in about an hour\.$/)
})

it('a signed-in buyer sends without OTP; OTP_REQUIRED (session gone) falls back to the OTP step', async () => {
  let calls = 0
  server.use(
    http.post('*/properties/:id/enquiries', () => {
      calls++
      if (calls === 1) return HttpResponse.json({ type: 'about:blank', title: 'x', status: 400, code: 'OTP_REQUIRED' }, { status: 400 })
      return undefined
    }),
  )
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginAs(user, '9811122233', 'Asha')
  await screen.findByRole('heading', { level: 1 })
  await act(() => router.navigate(propertyPath(active)))
  await screen.findByRole('heading', { level: 1, name: active.title })
  await user.click(screen.getAllByRole('button', { name: 'Enquire' })[0]!)
  const sheet = await screen.findByRole('dialog')
  expect(within(sheet).queryByLabelText('Digit 1')).not.toBeInTheDocument()
  await user.click(within(sheet).getByRole('button', { name: 'Send enquiry' }))
  await user.type(await within(sheet).findByLabelText('Digit 1'), MOCK_OTP)
  await user.click(within(sheet).getByRole('button', { name: 'Verify & send' }))
  expect(await within(sheet).findByText(/will contact you soon/)).toBeInTheDocument()
  expect(calls).toBe(2)
})

it('a signed-in buyer gets ENQUIRY_TOO_SOON hours inline without an OTP step', async () => {
  server.use(
    http.post('*/properties/:id/enquiries', () =>
      HttpResponse.json({ type: 'about:blank', title: 'x', status: 429, code: 'ENQUIRY_TOO_SOON' }, { status: 429, headers: { 'Retry-After': '36000' } }),
    ),
  )
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginAs(user, '9811122233', 'Asha')
  await screen.findByRole('heading', { level: 1 })
  await act(() => router.navigate(propertyPath(active)))
  await screen.findByRole('heading', { level: 1, name: active.title })
  await user.click(screen.getAllByRole('button', { name: 'Enquire' })[0]!)
  const sheet = await screen.findByRole('dialog')
  await user.click(within(sheet).getByRole('button', { name: 'Send enquiry' }))
  expect(await within(sheet).findByRole('alert')).toHaveTextContent(
    'You already enquired about this property today. You can send another in about 10 hours.',
  )
  expect(within(sheet).queryByLabelText('Digit 1')).not.toBeInTheDocument()
})
