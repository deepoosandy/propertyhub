import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { PropertyStatus } from '@/shared/api/types'
import { properties, toSummary } from '@/mocks/data'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const problem = (status: number, code: string) =>
  HttpResponse.json({ type: 'about:blank', title: code, status, code }, { status })

/** One listing per status (sale unless noted), served as the caller's own listings. */
function mine() {
  const base = properties.filter((p) => p.status === 'ACTIVE' && p.transactionType === 'SALE')
  const rent = properties.find((p) => p.status === 'ACTIVE' && p.transactionType === 'RENT')!
  const make = (i: number, status: PropertyStatus, title: string, src = base[i]!) => ({ ...toSummary(src), id: `QA${i}`, status, title })
  return [
    make(0, 'DRAFT', 'QA draft'),
    make(1, 'ACTIVE', 'QA live sale'),
    make(2, 'ACTIVE', 'QA live rent', rent),
    make(3, 'PAUSED', 'QA paused'),
    make(4, 'EXPIRED', 'QA expired'),
    make(5, 'REJECTED', 'QA rejected'),
    make(6, 'SUSPENDED', 'QA suspended'),
    make(7, 'SOLD', 'QA sold'),
    make(8, 'PENDING_REVIEW', 'QA pending'),
  ]
}

async function openMine() {
  const items = mine()
  server.use(
    http.get('*/me/properties', () => HttpResponse.json({ page: 0, size: 20, totalItems: items.length, totalPages: 1, items })),
    http.get('*/properties/:id', ({ params }) => {
      const s = items.find((i) => i.id === params.id)
      return s ? HttpResponse.json({ ...s, expiresAt: '2027-02-01T00:00:00Z', rejectionReason: 'POOR_PHOTOS' }) : problem(404, 'LISTING_NOT_FOUND')
    }),
  )
  const user = userEvent.setup()
  renderRoute('/account/listings')
  await loginAs(user)
  await screen.findByRole('heading', { name: 'My listings' })
  return user
}

const row = async (title: string) => (await screen.findByText(title)).closest('li')!
const buttons = (li: HTMLElement) => within(li).queryAllByRole('button').map((b) => b.textContent)

it('offers the contract transitions per status', async () => {
  await openMine()
  expect(buttons(await row('QA draft'))).toEqual(['Edit', 'Submit for review', 'Delete'])
  // Live rows also offer the owner's featured boost once the plans load (checkout.md).
  await waitFor(async () => expect(buttons(await row('QA live sale'))).toEqual(['View', 'Edit', 'Pause', 'Mark sold', 'Feature']))
  expect(buttons(await row('QA live rent'))).toEqual(['View', 'Edit', 'Pause', 'Mark rented', 'Feature'])
  expect(buttons(await row('QA paused'))).toEqual(['Edit', 'Resume', 'Mark sold'])
  // EXPIRED is not editable (backend Property.EDITABLE → 409 LISTING_NOT_EDITABLE): Renew only.
  expect(buttons(await row('QA expired'))).toEqual(['Renew'])
  expect(buttons(await row('QA rejected'))).toEqual(['Edit & resubmit', 'Resubmit', 'Delete'])
  expect(buttons(await row('QA suspended'))).toEqual([])
  expect(buttons(await row('QA sold'))).toEqual([])
  expect(buttons(await row('QA pending'))).toEqual(['Edit'])
  expect(within(await row('QA suspended')).getByText('Hidden by our team. Contact support for details.')).toBeInTheDocument()
  expect(await within(await row('QA rejected')).findByText('Not approved: Poor or missing photos')).toBeInTheDocument()
  expect(await within(await row('QA live sale')).findByText(/Live until/)).toBeInTheDocument()
})

it('sends PAUSE / RESUME / RENEW as status actions', async () => {
  const sent: Array<{ id: string; action: string }> = []
  server.use(
    http.post('*/properties/:id/status', async ({ params, request }) => {
      sent.push({ id: params.id as string, ...((await request.json()) as { action: string }) })
      return HttpResponse.json({ id: params.id, status: 'ACTIVE' })
    }),
  )
  const user = await openMine()
  await user.click(within(await row('QA live sale')).getByRole('button', { name: 'Pause' }))
  expect(await screen.findByText('Listing paused. It is hidden from search until you resume it.')).toBeInTheDocument()
  await user.click(within(await row('QA paused')).getByRole('button', { name: 'Resume' }))
  expect(await screen.findByText('Listing is live again.')).toBeInTheDocument()
  await user.click(within(await row('QA expired')).getByRole('button', { name: 'Renew' }))
  await waitFor(() => expect(sent).toHaveLength(3))
  expect(sent).toEqual([
    { id: 'QA1', action: 'PAUSE' },
    { id: 'QA3', action: 'RESUME' },
    { id: 'QA4', action: 'RENEW' },
  ])
})

it('asks before Mark sold and does nothing when cancelled', async () => {
  let calls = 0
  server.use(http.post('*/properties/:id/status', () => (calls++, HttpResponse.json({}))))
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
  const user = await openMine()
  await user.click(within(await row('QA live sale')).getByRole('button', { name: 'Mark sold' }))
  expect(confirm).toHaveBeenCalledWith('Mark as sold? It will stop appearing in search.')
  expect(calls).toBe(0)
  confirm.mockRestore()
})

it('explains LISTING_LIMIT_REACHED on submit and BROKER_NOT_VERIFIED on renew', async () => {
  server.use(
    http.post('*/properties/:id/submit', () => problem(409, 'LISTING_LIMIT_REACHED')),
    http.post('*/properties/:id/status', () => problem(403, 'BROKER_NOT_VERIFIED')),
  )
  const user = await openMine()
  await user.click(within(await row('QA draft')).getByRole('button', { name: 'Submit for review' }))
  expect(await screen.findByRole('alert')).toHaveTextContent("You've reached your plan's limit of active listings.")
  await user.click(within(await row('QA expired')).getByRole('button', { name: 'Renew' }))
  await waitFor(() =>
    expect(screen.getByRole('alert')).toHaveTextContent('Your broker profile is awaiting verification.'),
  )
})
