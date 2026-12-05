// QA (T-014): gaps vs docs/design/screens/crm.md, flows/crm.md and the /crm contract.
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, vi } from 'vitest'
import { server } from '@/mocks/node'
import { loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'
import { addDays, fromLocalInput, quickPicks, toLocalInput, weekStart } from '../time'

const BROKER = '9999900002'

interface Req {
  method: string
  url: URL
  body?: Record<string, unknown>
}
function capture() {
  const reqs: Req[] = []
  server.events.on('request:start', async ({ request }) => {
    const url = new URL(request.url)
    let body: Record<string, unknown> | undefined
    if (request.method !== 'GET') body = (await request.clone().json().catch(() => undefined)) as Record<string, unknown> | undefined
    reqs.push({ method: request.method, url, body })
  })
  return reqs
}

afterEach(() => {
  server.events.removeAllListeners()
  vi.unstubAllGlobals()
})

async function openAsBroker(path: string) {
  const user = userEvent.setup()
  const r = renderRoute(path)
  await loginNamed(user, BROKER)
  return { user, ...r }
}

async function openLead(name: string) {
  const ctx = await openAsBroker('/crm/leads')
  await ctx.user.click(await screen.findByRole('link', { name }))
  await screen.findByRole('heading', { level: 1, name })
  return ctx
}

const problem = (status: number, code: string, extra: Record<string, unknown> = {}) =>
  HttpResponse.json({ type: 'about:blank', title: code, status, code, ...extra }, { status })

const leadGets = (reqs: Req[]) => reqs.filter((r) => r.method === 'GET' && r.url.pathname.endsWith('/crm/leads'))

describe('gate', () => {
  it('treats CRM_BROKER_NOT_VERIFIED without a status as UNVERIFIED (never a toast)', async () => {
    server.use(http.get('*/crm/*', () => problem(403, 'CRM_BROKER_NOT_VERIFIED')))
    await openAsBroker('/crm/visits')
    await waitFor(() => expect(screen.getByRole('heading', { name: 'Get verified to use the CRM' })).toBeInTheDocument())
    expect(screen.getByText('Not verified')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Complete broker profile' })).toHaveAttribute('href', '/account#broker')
  })

  it('shows the REJECTED body copy', async () => {
    server.use(http.get('*/crm/*', () => problem(403, 'CRM_BROKER_NOT_VERIFIED', { verificationStatus: 'REJECTED' })))
    await openAsBroker('/crm/leads')
    await waitFor(() => expect(screen.getByText(/Your verification was not approved/)).toBeInTheDocument())
  })

  it('the real mock gate answers CRM_ACCESS_DENIED for a plain user', async () => {
    const user = userEvent.setup()
    renderRoute('/crm')
    await loginNamed(user, '9876500001').catch(() => undefined)
    // A new user is asked for a name first.
    const nameField = await screen.findByLabelText('Your name').catch(() => null)
    if (nameField) {
      await user.type(nameField, 'Plain User')
      await user.click(screen.getByRole('button', { name: 'Continue' }))
    }
    await waitFor(() => expect(screen.getByRole('heading', { name: 'The CRM is for brokers' })).toBeInTheDocument())
    expect(screen.getByRole('link', { name: 'Enquiries received ›' })).toHaveAttribute('href', '/me/enquiries/received')
  })
})

describe('dashboard', () => {
  it('renders the count tiles from /crm/dashboard and the stage counts', async () => {
    server.use(
      http.get('*/crm/dashboard', () =>
        HttpResponse.json({
          newLeads: 12, followUpsDueToday: 3, overdueFollowUps: 2, visitsToday: 1, visitsThisWeek: 4, activeListings: 5,
          stageCounts: { NEW: 7, CONTACTED: 6, SITE_VISIT_SCHEDULED: 5, NEGOTIATION: 4, WON: 3, LOST: 2 },
        }),
      ),
    )
    const reqs = capture()
    await openAsBroker('/crm')
    const tile = (label: string, n: number) => screen.findByRole('link', { name: new RegExp(`^${label.replace(/[()]/g, '\\$&')}\\s*${n}$`) })
    expect(await tile('Overdue', 2)).toHaveAttribute('href', '/crm/leads?due=OVERDUE')
    expect(await tile('Due today', 3)).toHaveAttribute('href', '/crm/leads?due=TODAY')
    expect(await tile('New leads (7 days)', 12)).toBeInTheDocument()
    expect(await tile('Visits this week', 4)).toHaveAttribute('href', '/crm/visits')
    const negotiation = await screen.findByRole('link', { name: /Negotiation\s*4/ })
    expect(negotiation).toHaveAttribute('href', '/crm/leads?stage=NEGOTIATION')
    // Section queries (flows/crm.md): OVERDUE, TODAY and NEW sorted by CREATED.
    await waitFor(() => {
      const qs = leadGets(reqs).map((r) => r.url.searchParams)
      expect(qs.some((p) => p.get('followUpDue') === 'OVERDUE')).toBe(true)
      expect(qs.some((p) => p.get('followUpDue') === 'TODAY')).toBe(true)
      expect(qs.some((p) => p.get('stage') === 'NEW' && p.get('sort') === 'CREATED')).toBe(true)
    })
    // Visits today: one IST day.
    const visit = reqs.find((r) => r.url.pathname.endsWith('/crm/site-visits'))!
    const from = Date.parse(visit.url.searchParams.get('from')!)
    const to = Date.parse(visit.url.searchParams.get('to')!)
    expect(to - from).toBe(86_400_000)
    expect(new Date(from).toISOString()).toMatch(/T18:30:00\.000Z$/)
  })
})

describe('leads list (phone)', () => {
  it('sends stage, source, city, due and q as query params and clears them', async () => {
    const reqs = capture()
    const { user, router } = await openAsBroker('/crm/leads')
    await screen.findByRole('link', { name: 'Rahul Srivastava' })
    const last = () => leadGets(reqs).at(-1)!.url.searchParams

    await user.click(screen.getByRole('tab', { name: 'Contacted' }))
    await waitFor(() => expect(last().get('stage')).toBe('CONTACTED'))
    await user.selectOptions(screen.getByLabelText('Source'), 'REFERRAL')
    await waitFor(() => expect(last().get('source')).toBe('REFERRAL'))
    await user.selectOptions(screen.getByLabelText('City'), 'lucknow')
    await waitFor(() => expect(last().get('city')).toBe('lucknow'))
    await user.selectOptions(screen.getByLabelText('Follow-up'), 'OVERDUE')
    await waitFor(() => expect(last().get('followUpDue')).toBe('OVERDUE'))
    await user.type(screen.getByLabelText('Search leads'), 'Rah')
    await waitFor(() => expect(last().get('q')).toBe('Rah'))
    const p = last()
    expect(p.get('stage')).toBe('CONTACTED')
    expect(p.get('size')).toBe('20')
    expect(p.get('page')).toBe('0')
    expect(p.has('sort')).toBe(false) // API default NEXT_FOLLOW_UP
    expect(await screen.findByText('No leads match')).toBeInTheDocument()

    await user.click(screen.getAllByRole('button', { name: 'Clear filters' })[0]!)
    // The unfiltered page is served from the cache, so check the URL instead of the last request.
    await waitFor(() => expect(router.state.location.search).toBe(''))
    expect(screen.getByLabelText('Search leads')).toHaveValue('')
    expect(await screen.findByText('6 leads · Sorted by next follow-up')).toBeInTheDocument()
  })

  it('reads filters from the URL (dashboard tiles deep-link with due=)', async () => {
    const reqs = capture()
    await openAsBroker('/crm/leads?due=OVERDUE&stage=NEW')
    expect(await screen.findByRole('link', { name: 'Rahul Srivastava' })).toBeInTheDocument()
    const p = leadGets(reqs).at(-1)!.url.searchParams
    expect(p.get('followUpDue')).toBe('OVERDUE')
    expect(p.get('stage')).toBe('NEW')
    expect(p.has('due')).toBe(false)
  })

  it('ignores unknown filter values in the URL', async () => {
    const reqs = capture()
    await openAsBroker('/crm/leads?stage=BOGUS&source=x&due=never')
    await screen.findByRole('link', { name: 'Rahul Srivastava' })
    const p = leadGets(reqs).at(-1)!.url.searchParams
    expect(p.has('stage') || p.has('source') || p.has('followUpDue')).toBe(false)
  })

  it('pages with "Load more" (20 per page) until the last page', async () => {
    const make = (i: number) => ({
      id: `01JQALEAD${String(i).padStart(17, '0')}`, contactName: `Lead ${i}`, contactPhone: `+9190000${String(i).padStart(5, '0')}`,
      source: 'MANUAL', stage: 'NEW', city: { id: '01JCITYLKO0000000000000000', name: 'Lucknow', slug: 'lucknow' },
      interestedProperties: [], createdAt: new Date().toISOString(), archived: false, version: 0,
    })
    const all = Array.from({ length: 45 }, (_, i) => make(i + 1))
    const pages: string[] = []
    server.use(
      http.get('*/crm/leads', ({ request }) => {
        const sp = new URL(request.url).searchParams
        const page = Number(sp.get('page') ?? 0)
        const size = Number(sp.get('size') ?? 20)
        pages.push(`${page}/${size}`)
        return HttpResponse.json({ page, size, totalItems: 45, totalPages: 3, items: all.slice(page * size, page * size + size) })
      }),
    )
    const { user } = await openAsBroker('/crm/leads')
    expect(await screen.findByText('45 leads · Sorted by next follow-up')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Lead 20' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Lead 21' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Load more' }))
    expect(await screen.findByRole('link', { name: 'Lead 40' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Load more' }))
    expect(await screen.findByRole('link', { name: 'Lead 45' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument()
    expect(pages).toEqual(expect.arrayContaining(['0/20', '1/20', '2/20']))
  })

  it('shows "No leads yet" with Add lead when the broker has none', async () => {
    server.use(http.get('*/crm/leads', () => HttpResponse.json({ page: 0, size: 20, totalItems: 0, totalPages: 0, items: [] })))
    await openAsBroker('/crm/leads')
    expect(await screen.findByText('No leads yet')).toBeInTheDocument()
    for (const a of screen.getAllByRole('link', { name: 'Add lead' })) expect(a).toHaveAttribute('href', '/crm/leads/new')
  })
})

describe('leads board (desktop)', () => {
  const desktop = () =>
    vi.stubGlobal('matchMedia', (q: string) => ({
      matches: q.includes('1024'), media: q, onchange: null,
      addEventListener: () => undefined, removeEventListener: () => undefined,
      addListener: () => undefined, removeListener: () => undefined, dispatchEvent: () => false,
    }))

  it('loads one column per stage (size 20) and moves a lead to Lost from the keyboard', async () => {
    desktop()
    const reqs = capture()
    const { user } = await openAsBroker('/crm/leads')
    const col = await screen.findByRole('region', { name: 'New' })
    await within(col).findByRole('link', { name: 'Rahul Srivastava' })
    await waitFor(() => {
      const stages = leadGets(reqs).filter((r) => r.url.searchParams.get('size') === '20').map((r) => r.url.searchParams.get('stage')).filter(Boolean)
      expect(new Set(stages)).toEqual(new Set(['NEW', 'CONTACTED', 'SITE_VISIT_SCHEDULED', 'NEGOTIATION', 'WON', 'LOST']))
    })
    expect(screen.queryByRole('tablist', { name: 'Stage' })).not.toBeInTheDocument()

    const move = within(col).getByRole('button', { name: 'Move Rahul Srivastava to another stage' })
    move.focus()
    await user.keyboard('{Enter}')
    let sheet = await screen.findByRole('dialog', { name: 'Move to' })
    // Esc: the native <dialog> fires `cancel`.
    fireEvent(sheet, new Event('cancel', { cancelable: true }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Move to' })).not.toBeInTheDocument())

    move.focus()
    await user.keyboard(' ')
    sheet = await screen.findByRole('dialog', { name: 'Move to' })
    within(sheet).getByRole('button', { name: 'Lost' }).focus()
    await user.keyboard('{Enter}')
    const lost = await screen.findByRole('dialog', { name: 'Why was this lead lost?' })
    await user.selectOptions(within(lost).getByLabelText('Reason'), 'NOT_REACHABLE')
    await user.type(within(lost).getByLabelText('Note (optional)'), 'Phone off')
    await user.click(within(lost).getByRole('button', { name: 'Mark as lost' }))
    expect(await screen.findByText('Lead marked as lost.')).toBeInTheDocument()
    const patch = reqs.find((r) => r.method === 'PATCH')!
    expect(patch.body).toEqual({ stage: 'LOST', version: 0, lostReason: 'NOT_REACHABLE', lostNote: 'Phone off' })
    const lostCol = screen.getByRole('region', { name: 'Lost' })
    expect(await within(lostCol).findByRole('link', { name: 'Rahul Srivastava' })).toBeInTheDocument()
  })

  it('switches to the list view with view=list', async () => {
    desktop()
    await openAsBroker('/crm/leads?view=list')
    expect(await screen.findByRole('tablist', { name: 'Stage' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'New' })).not.toBeInTheDocument()
  })
})

describe('lead detail', () => {
  it('reopens a LOST lead without lost fields', async () => {
    const reqs = capture()
    const { user } = await openLead('Vikas Gupta')
    expect(screen.getByText("Lost: Budget doesn't match")).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Stage: Lost. Change stage' }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Move to' })).getByRole('button', { name: 'Contacted' }))
    expect(await screen.findByText('Stage updated.')).toBeInTheDocument()
    expect(reqs.find((r) => r.method === 'PATCH')!.body).toEqual({ stage: 'CONTACTED', version: 0 })
    expect(await screen.findByRole('button', { name: 'Stage: Contacted. Change stage' })).toBeInTheDocument()
  })

  it('asks for confirmation before WON', async () => {
    const reqs = capture()
    const { user } = await openLead('Amit Verma')
    await user.click(screen.getByRole('button', { name: 'Stage: Negotiation. Change stage' }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Move to' })).getByRole('button', { name: 'Won' }))
    const confirm = await screen.findByRole('dialog', { name: 'Mark as won?' })
    expect(reqs.some((r) => r.method === 'PATCH')).toBe(false)
    await user.click(within(confirm).getByRole('button', { name: 'Mark as won' }))
    expect(await screen.findByText('Lead marked as won.')).toBeInTheDocument()
  })

  it('shows the server LOST_REASON_REQUIRED / INVALID_LOST_REASON copy inline', async () => {
    server.use(http.patch('*/crm/leads/:id', () => problem(400, 'INVALID_LOST_REASON')))
    const { user } = await openLead('Rahul Srivastava')
    await user.click(screen.getByRole('button', { name: 'Stage: New. Change stage' }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Move to' })).getByRole('button', { name: 'Lost' }))
    const lost = await screen.findByRole('dialog', { name: 'Why was this lead lost?' })
    await user.selectOptions(within(lost).getByLabelText('Reason'), 'OTHER')
    await user.click(within(lost).getByRole('button', { name: 'Mark as lost' }))
    expect(await within(lost).findByRole('alert')).toHaveTextContent('Pick a reason from the list.')
  })

  it('shows 404 as "This lead no longer exists." with Back to leads', async () => {
    await openAsBroker('/crm/leads/01JNOPE00000000000000000000')
    expect(await screen.findByText('This lead no longer exists.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to leads' })).toHaveAttribute('href', '/crm/leads')
  })

  it('reschedules and cancels a follow-up with the contract bodies', async () => {
    const reqs = capture()
    const { user } = await openLead('Rahul Srivastava')
    await user.click(screen.getByRole('button', { name: 'Reschedule' }))
    const sheet = await screen.findByRole('dialog', { name: 'Reschedule follow-up' })
    await user.click(within(sheet).getByRole('button', { name: 'Reschedule' }))
    expect(within(sheet).getByText('Pick a date and time.')).toBeInTheDocument()
    await user.click(within(sheet).getByRole('button', { name: 'In 3 days' }))
    await user.click(within(sheet).getByRole('button', { name: 'Reschedule' }))
    expect(await screen.findByText('Follow-up rescheduled.')).toBeInTheDocument()
    const re = reqs.find((r) => r.method === 'PATCH' && r.url.pathname.includes('/crm/follow-ups/'))!
    expect(Object.keys(re.body!)).toEqual(['dueAt'])
    expect(Date.parse(re.body!.dueAt as string)).toBeGreaterThan(Date.now() + 2 * 86_400_000)

    await user.click(await screen.findByRole('button', { name: 'Cancel follow-up' }))
    const cancel = await screen.findByRole('dialog', { name: 'Cancel this follow-up?' })
    await user.click(within(cancel).getByRole('button', { name: 'Cancel follow-up' }))
    expect(await screen.findByText('Follow-up cancelled.')).toBeInTheDocument()
    expect(reqs.filter((r) => r.method === 'PATCH').at(-1)!.body).toEqual({ status: 'CANCELLED' })
    expect(await screen.findByRole('button', { name: '+ Schedule follow-up' })).toBeInTheDocument()
  })

  it('rejects a past custom follow-up time without calling the API', async () => {
    const reqs = capture()
    const { user } = await openLead('Sana Khan')
    await user.click(screen.getByRole('button', { name: '+ Schedule follow-up' }))
    const sheet = await screen.findByRole('dialog', { name: 'Schedule follow-up' })
    await user.click(within(sheet).getByRole('button', { name: 'Pick date & time' }))
    fireEvent.change(within(sheet).getByLabelText('Date and time'), { target: { value: '2020-01-01T10:00' } })
    await user.click(within(sheet).getByRole('button', { name: 'Schedule' }))
    expect(within(sheet).getByText('Pick a time in the future.')).toBeInTheDocument()
    expect(reqs.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/follow-ups'))).toBe(false)
  })

  it('marks a visit as no-show and cancels another with the contract bodies', async () => {
    const reqs = capture()
    const { user } = await openLead('Priya Mishra')
    await user.click(screen.getByRole('button', { name: 'More actions for visit with Priya Mishra' }))
    await user.click(screen.getByRole('button', { name: 'No-show' }))
    const sheet = await screen.findByRole('dialog', { name: 'Mark as no-show?' })
    await user.type(within(sheet).getByLabelText('Reason (optional)'), 'Did not come')
    await user.click(within(sheet).getByRole('button', { name: 'Mark no-show' }))
    expect(await screen.findByText('Visit marked as no-show.')).toBeInTheDocument()
    expect(reqs.find((r) => r.method === 'PATCH')!.body).toEqual({ status: 'NO_SHOW', outcomeNote: 'Did not come' })
    expect(await screen.findByText('No-show')).toBeInTheDocument()
  })

  it('cancels a visit; rating is only sent with COMPLETED and is optional', async () => {
    const reqs = capture()
    const { user } = await openLead('Priya Mishra')
    await user.click(screen.getByRole('button', { name: 'More actions for visit with Priya Mishra' }))
    await user.click(screen.getByRole('button', { name: 'Cancel visit' }))
    const sheet = await screen.findByRole('dialog', { name: 'Cancel this visit?' })
    await user.click(within(sheet).getByRole('button', { name: 'Cancel visit' }))
    expect(await screen.findByText('Visit cancelled.')).toBeInTheDocument()
    expect(reqs.find((r) => r.method === 'PATCH')!.body).toEqual({ status: 'CANCELLED' })
  })

  it('offers exactly five rating radios (1–5) and completes without a rating', async () => {
    const reqs = capture()
    const { user } = await openLead('Priya Mishra')
    await user.click(screen.getByRole('button', { name: 'Mark visit with Priya Mishra completed' }))
    const sheet = await screen.findByRole('dialog', { name: 'Visit completed' })
    const radios = within(sheet).getAllByRole('radio')
    expect(radios.map((r) => r.getAttribute('aria-label'))).toEqual(['1 of 5', '2 of 5', '3 of 5', '4 of 5', '5 of 5'])
    await user.click(within(sheet).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Visit marked completed.')).toBeInTheDocument()
    expect(reqs.find((r) => r.method === 'PATCH')!.body).toEqual({ status: 'COMPLETED' })
  })

  it('retries a visit CONCURRENT_UPDATE once and succeeds silently on the retry', async () => {
    let calls = 0
    server.use(
      http.patch('*/crm/site-visits/:id', () => {
        calls++
        if (calls === 1) return problem(409, 'CONCURRENT_UPDATE', { retryable: true })
        return undefined // fall through to the mock
      }),
    )
    const { user } = await openLead('Priya Mishra')
    await user.click(screen.getByRole('button', { name: 'Mark visit with Priya Mishra completed' }))
    const sheet = await screen.findByRole('dialog', { name: 'Visit completed' })
    await user.click(within(sheet).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Visit marked completed.')).toBeInTheDocument()
    expect(calls).toBe(2)
    expect(screen.queryByText('Someone updated this at the same moment. Please try again.')).not.toBeInTheDocument()
  })

  it('shows SITE_VISIT_CLOSED copy inline in the sheet', async () => {
    server.use(http.patch('*/crm/site-visits/:id', () => problem(409, 'SITE_VISIT_CLOSED')))
    const { user } = await openLead('Priya Mishra')
    await user.click(screen.getByRole('button', { name: 'Mark visit with Priya Mishra completed' }))
    const sheet = await screen.findByRole('dialog', { name: 'Visit completed' })
    await user.click(within(sheet).getByRole('button', { name: 'Save' }))
    expect(await within(sheet).findByRole('alert')).toHaveTextContent('This visit was already updated. Refreshing.')
  })

  it('archives and restores a lead; edits are locked while archived', async () => {
    const reqs = capture()
    const { user } = await openLead('Sana Khan')
    await user.click(screen.getAllByRole('button', { name: /More actions|⋯ More/ })[0]!)
    await user.click(within(await screen.findByRole('dialog', { name: 'More actions' })).getByRole('button', { name: 'Archive lead' }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Archive this lead?' })).getByRole('button', { name: 'Archive' }))
    expect(await screen.findByText('Lead archived.')).toBeInTheDocument()
    expect(await screen.findByText('This lead is archived.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Stage: New. Change stage' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: '+ Note' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Edit ›' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Restore' }))
    expect(await screen.findByText('Lead restored.')).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByText('This lead is archived.')).not.toBeInTheDocument())
    expect(reqs.filter((r) => r.method === 'POST').map((r) => r.url.pathname.split('/').at(-1))).toEqual(
      expect.arrayContaining(['archive', 'unarchive']),
    )
  })

  it('links to the live lead when restore answers LEAD_DUPLICATE', async () => {
    const live = '01JQALIVE00000000000000000'
    server.use(http.post('*/crm/leads/:id/unarchive', () => problem(409, 'LEAD_DUPLICATE', { leadId: live })))
    const { user } = await openLead('Sana Khan')
    await user.click(screen.getAllByRole('button', { name: /More actions|⋯ More/ })[0]!)
    await user.click(within(await screen.findByRole('dialog', { name: 'More actions' })).getByRole('button', { name: 'Archive lead' }))
    await user.click(within(await screen.findByRole('dialog', { name: 'Archive this lead?' })).getByRole('button', { name: 'Archive' }))
    await user.click(await screen.findByRole('button', { name: 'Restore' }))
    expect(await screen.findByText(/You already have a lead for this number\./)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open existing lead' })).toHaveAttribute('href', `/crm/leads/${live}`)
  })

  it('a failed Call log is silent and still opens "How did it go?"', async () => {
    let posts = 0
    server.use(
      http.post('*/crm/leads/:id/activities', () => {
        posts++
        return problem(500, 'INTERNAL_ERROR')
      }),
    )
    const { user } = await openLead('Sana Khan')
    const bar = screen.getAllByRole('button', { name: 'WhatsApp Sana Khan' })
    const open = vi.fn()
    vi.stubGlobal('open', open)
    await user.click(bar[bar.length - 1]!)
    expect(open).toHaveBeenCalledWith(expect.stringMatching(/^https:\/\/wa\.me\/919833344455\?text=/), '_blank', 'noopener')
    expect(await screen.findByRole('dialog', { name: 'WhatsApp with Sana Khan' }, { timeout: 4000 })).toBeInTheDocument()
    expect(posts).toBe(1)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.queryByText(/Something went wrong/i)).not.toBeInTheDocument()
  })

  it('shows PROPERTY_NOT_ALLOWED copy when adding a property is refused', async () => {
    server.use(http.patch('*/crm/leads/:id', () => problem(400, 'PROPERTY_NOT_ALLOWED')))
    const { user } = await openLead('Sana Khan')
    await user.click(screen.getByRole('button', { name: '+ Add' }))
    const sheet = await screen.findByRole('dialog', { name: 'Add a property' })
    await user.click(within(sheet).getByRole('tab', { name: /^Search/ }))
    const add = await within(sheet).findAllByRole('button', { name: /^Add / })
    await user.click(add[0]!)
    expect(await within(sheet).findByRole('alert')).toHaveTextContent(
      "This listing can't be added. Pick an active listing, one of your own, or one the buyer enquired about.",
    )
  })
})

describe('lead form', () => {
  it('validates name, phone and city before calling the API', async () => {
    const reqs = capture()
    const { user } = await openAsBroker('/crm/leads/new')
    await user.click(await screen.findByRole('button', { name: 'Save lead' }))
    expect(await screen.findByText('Enter a name')).toBeInTheDocument()
    expect(screen.getByText('Enter a 10-digit mobile number.')).toBeInTheDocument()
    expect(screen.getAllByText('Choose a city').length).toBeGreaterThanOrEqual(1)
    await user.type(screen.getByLabelText('Mobile number'), '12345')
    await user.click(screen.getByRole('button', { name: 'Save lead' }))
    expect(await screen.findByText('Enter a 10-digit mobile number.')).toBeInTheDocument()
    expect(reqs.some((r) => r.method === 'POST' && r.url.pathname.endsWith('/crm/leads'))).toBe(false)
  })

  it('offers only the broker operating cities and sends the slug with +91 phone', async () => {
    const reqs = capture()
    const { user } = await openAsBroker('/crm/leads/new')
    await user.type(await screen.findByLabelText('Name'), 'Meera')
    await user.type(screen.getByLabelText('Mobile number'), '9000022222')
    const city = screen.getByLabelText('City')
    await within(city).findByRole('option', { name: 'Balrampur' })
    await user.selectOptions(city, 'balrampur')
    await user.click(screen.getByRole('button', { name: 'Save lead' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Meera' })).toBeInTheDocument()
    const post = reqs.find((r) => r.method === 'POST' && r.url.pathname.endsWith('/crm/leads'))!
    expect(post.body).toMatchObject({ contactName: 'Meera', contactPhone: '+919000022222', city: 'balrampur', source: 'MANUAL' })
  })

  it('shows CITY_NOT_SERVED under City', async () => {
    server.use(http.post('*/crm/leads', () => problem(400, 'CITY_NOT_SERVED')))
    const { user } = await openAsBroker('/crm/leads/new')
    await user.type(await screen.findByLabelText('Name'), 'Meera')
    await user.type(screen.getByLabelText('Mobile number'), '9000022222')
    await user.selectOptions(screen.getByLabelText('City'), await screen.findByRole('option', { name: 'Lucknow' }))
    await user.click(screen.getByRole('button', { name: 'Save lead' }))
    expect(await screen.findByText("That city isn't one of your operating cities.")).toBeInTheDocument()
  })

  it('edits a lead with its version and only sends the phone when it changed', async () => {
    const reqs = capture()
    const { user } = await openLead('Priya Mishra')
    await user.click(screen.getByRole('link', { name: 'Edit ›' }))
    const name = await screen.findByLabelText('Name')
    await user.clear(name)
    await user.type(name, 'Priya M')
    await user.click(screen.getByRole('button', { name: /Save/ }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Priya M' })).toBeInTheDocument()
    const patch = reqs.find((r) => r.method === 'PATCH')!
    expect(patch.body).toMatchObject({ version: 0, contactName: 'Priya M' })
    expect(patch.body).not.toHaveProperty('contactPhone')
  })
})

describe('visits week (Asia/Kolkata)', () => {
  it('weekStart is Monday 00:00 IST around the UTC day boundary', () => {
    // Mon 7 Dec 2026 01:30 IST is still Sunday in UTC.
    expect(weekStart(new Date('2026-12-06T20:00:00Z')).toISOString()).toBe('2026-12-06T18:30:00.000Z')
    // Sun 6 Dec 23:30 IST belongs to the week of Mon 30 Nov.
    expect(weekStart(new Date('2026-12-06T18:00:00Z')).toISOString()).toBe('2026-11-29T18:30:00.000Z')
    expect(weekStart(new Date('2026-12-06T20:00:00Z'), -1).toISOString()).toBe('2026-11-29T18:30:00.000Z')
    expect(addDays(weekStart(new Date('2026-12-06T20:00:00Z')), 7).toISOString()).toBe('2026-12-13T18:30:00.000Z')
  })

  it('datetime-local round-trips in IST and quick picks are IST wall-clock', () => {
    expect(fromLocalInput('2026-12-07T10:00')).toBe('2026-12-07T04:30:00.000Z')
    expect(toLocalInput('2026-12-07T04:30:00.000Z')).toBe('2026-12-07T10:00')
    expect(fromLocalInput('')).toBeUndefined()
    const picks = quickPicks(new Date('2026-12-07T13:00:00Z')) // 18:30 IST: too late for "Later today 6 PM"
    expect(picks.map((p) => p.label)).toEqual(['Tomorrow 10 AM', 'In 3 days', 'Next week'])
    expect(picks[0]!.at.toISOString()).toBe('2026-12-08T04:30:00.000Z')
    expect(quickPicks(new Date('2026-12-07T04:00:00Z'))[0]).toMatchObject({ label: 'Later today 6 PM' })
  })

  it('requests Mon–Sun IST ranges and moves by whole weeks', async () => {
    const reqs = capture()
    const { user } = await openAsBroker('/crm/visits')
    expect(await screen.findByText('This week')).toBeInTheDocument()
    const ranges = () =>
      reqs.filter((r) => r.url.pathname.endsWith('/crm/site-visits')).map((r): [string, string] => [r.url.searchParams.get('from')!, r.url.searchParams.get('to')!])
    await waitFor(() => expect(ranges().length).toBeGreaterThan(0))
    const [from0, to0] = ranges()[0]!
    expect(from0).toBe(weekStart(new Date()).toISOString())
    expect(from0).toMatch(/T18:30:00\.000Z$/)
    expect(new Date(from0).getUTCDay()).toBe(0) // Sunday 18:30 UTC = Monday 00:00 IST
    expect(Date.parse(to0) - Date.parse(from0)).toBe(7 * 86_400_000)

    await user.click(screen.getByRole('button', { name: 'Next week' }))
    expect(await screen.findByText('Next week')).toBeInTheDocument()
    await waitFor(() => expect(ranges().at(-1)![0]).toBe(addDays(new Date(from0), 7).toISOString()))
    await user.click(screen.getByRole('button', { name: 'Previous week' }))
    await user.click(screen.getByRole('button', { name: 'Previous week' }))
    expect(await screen.findByText('Last week')).toBeInTheDocument()
    await waitFor(() => expect(ranges().at(-1)![0]).toBe(addDays(new Date(from0), -7).toISOString()))
  })

  it('shows the empty state for a week without visits', async () => {
    await openAsBroker('/crm/visits?week=5')
    expect(await screen.findByText('No visits this week')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Go to leads' })).toHaveAttribute('href', '/crm/leads')
  })
})

describe('fix round 1 (re-check)', () => {
  it('a BROKER answered CRM_ACCESS_DENIED gets the neutral gate, not "Become a broker"', async () => {
    server.use(http.get('*/crm/*', () => problem(403, 'CRM_ACCESS_DENIED')))
    await openAsBroker('/crm')
    await waitFor(() => expect(screen.getByRole('heading', { name: "The CRM isn't available on your account right now" })).toBeInTheDocument())
    expect(screen.queryByRole('link', { name: 'Become a broker' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Enquiries received ›' })).toBeInTheDocument()
  })

  it('the under-review gate makes no notification promise', async () => {
    server.use(http.get('*/crm/*', () => problem(403, 'CRM_BROKER_NOT_VERIFIED', { verificationStatus: 'PENDING' })))
    await openAsBroker('/crm')
    await waitFor(() => expect(screen.getByText("We're checking your broker details.")).toBeInTheDocument())
    expect(screen.queryByText(/notification/i)).not.toBeInTheDocument()
  })

  it('board mode sends no stage-less list query', async () => {
    vi.stubGlobal('matchMedia', (q: string) => ({
      matches: q.includes('1024'), media: q, onchange: null,
      addEventListener: () => undefined, removeEventListener: () => undefined,
      addListener: () => undefined, removeListener: () => undefined, dispatchEvent: () => false,
    }))
    const reqs = capture()
    await openAsBroker('/crm/leads')
    await within(await screen.findByRole('region', { name: 'Won' })).findByRole('link', { name: 'Neha Singh' })
    await waitFor(() => expect(leadGets(reqs).length).toBe(6))
    expect(leadGets(reqs).every((r) => r.url.searchParams.has('stage'))).toBe(true)
  })

  it('a lead PATCH CONCURRENT_UPDATE is retried once, then one toast and no inline error', async () => {
    let calls = 0
    server.use(
      http.patch('*/crm/leads/:id', () => {
        calls++
        return problem(409, 'CONCURRENT_UPDATE', { retryable: true })
      }),
    )
    const { user } = await openLead('Rahul Srivastava')
    await user.click(screen.getByRole('button', { name: 'Stage: New. Change stage' }))
    const sheet = await screen.findByRole('dialog', { name: 'Move to' })
    await user.click(within(sheet).getByRole('button', { name: 'Contacted' }))
    expect(await screen.findByText('Someone updated this at the same moment. Please try again.')).toBeInTheDocument()
    expect(screen.getAllByText('Someone updated this at the same moment. Please try again.')).toHaveLength(1)
    expect(calls).toBe(2)
    expect(within(sheet).queryByRole('alert')).not.toBeInTheDocument()
  })

  it('a create CONCURRENT_UPDATE that succeeds on retry is invisible', async () => {
    let calls = 0
    server.use(
      http.post('*/crm/leads/:id/activities', () => {
        calls++
        return calls === 1 ? problem(409, 'CONCURRENT_UPDATE', { retryable: true }) : undefined
      }),
    )
    const { user } = await openLead('Sana Khan')
    await user.click(screen.getByRole('button', { name: '+ Note' }))
    const sheet = await screen.findByRole('dialog', { name: 'Add to timeline' })
    await user.type(within(sheet).getByLabelText('Note'), 'Prefers mornings')
    await user.click(within(sheet).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Added to the timeline.')).toBeInTheDocument()
    expect(calls).toBe(2)
    expect(screen.queryByText('Someone updated this at the same moment. Please try again.')).not.toBeInTheDocument()
  })

  it('"New leads (7 days)" opens all leads newest first; the NEW section is "Not contacted yet"', async () => {
    const reqs = capture()
    const { user } = await openAsBroker('/crm')
    const tile = await screen.findByRole('link', { name: /^New leads \(7 days\)/ })
    expect(tile).toHaveAttribute('href', '/crm/leads?sort=CREATED')
    expect(await screen.findByRole('heading', { name: /^Not contacted yet/ })).toBeInTheDocument()
    await user.click(tile)
    expect(await screen.findByText(/· Newest first$/)).toBeInTheDocument()
    const p = leadGets(reqs).at(-1)!.url.searchParams
    expect(p.get('sort')).toBe('CREATED')
    expect(p.has('stage')).toBe(false)
  })
})
