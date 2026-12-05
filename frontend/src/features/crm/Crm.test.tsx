import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'

const BROKER = '9999900002'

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

const forbidden = (code: string, verificationStatus?: string) =>
  server.use(
    http.get('*/crm/*', () =>
      HttpResponse.json({ type: 'about:blank', title: 'Forbidden', status: 403, code, ...(verificationStatus ? { verificationStatus } : {}) }, { status: 403 }),
    ),
  )

describe('CRM gate (the API decides)', () => {
  it.each([
    ['UNVERIFIED', 'Get verified to use the CRM', 'Not verified', 'Complete broker profile'],
    ['PENDING', 'Your verification is under review', 'Under review', undefined],
    ['REJECTED', 'Get verified to use the CRM', 'Not approved', 'Update broker profile'],
  ])('shows the %s gate', async (status, title, badge, cta) => {
    forbidden('CRM_BROKER_NOT_VERIFIED', status)
    await openAsBroker('/crm')
    await waitFor(() => expect(screen.getByRole('heading', { name: title })).toBeInTheDocument())
    expect(screen.getByText(badge)).toBeInTheDocument()
    if (cta) expect(screen.getByRole('link', { name: cta })).toHaveAttribute('href', '/account#broker')
    else expect(screen.queryByRole('link', { name: /broker profile/ })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Enquiries received ›' })).toBeInTheDocument()
    expect(screen.queryByText(/working days/)).not.toBeInTheDocument()
  })

  it('tells non-brokers the CRM is for brokers', async () => {
    const user = userEvent.setup()
    renderRoute('/crm/leads')
    await loginAs(user)
    await waitFor(() => expect(screen.getByRole('heading', { name: 'The CRM is for brokers' })).toBeInTheDocument())
    expect(screen.getByRole('link', { name: 'Become a broker' })).toHaveAttribute('href', '/account#broker')
  })

  it('shows neutral copy to a broker the API refuses (CRM_ACCESS_DENIED)', async () => {
    forbidden('CRM_ACCESS_DENIED')
    await openAsBroker('/crm')
    await waitFor(() => expect(screen.getByRole('heading', { name: "The CRM isn't available on your account right now" })).toBeInTheDocument())
    expect(screen.queryByRole('link', { name: 'Become a broker' })).not.toBeInTheDocument()
    expect(screen.queryByText(/Register as a broker/)).not.toBeInTheDocument()
  })
})

it('shows the dashboard counts and sections for a verified broker', async () => {
  await openAsBroker('/crm')
  expect(await screen.findByRole('heading', { name: /Overdue follow-ups \(1\)/ })).toBeInTheDocument()
  expect(await screen.findByRole('heading', { name: 'Pipeline' })).toBeInTheDocument()
  expect(screen.getAllByRole('navigation', { name: 'CRM' })).toHaveLength(2) // desktop rail + phone bar
})

it('changes the stage to Lost only with a reason', async () => {
  const { user } = await openLead('Rahul Srivastava')
  await user.click(screen.getByRole('button', { name: 'Stage: New. Change stage' }))
  const picker = await screen.findByRole('dialog', { name: 'Move to' })
  await user.click(within(picker).getByRole('button', { name: 'Lost' }))
  const lost = await screen.findByRole('dialog', { name: 'Why was this lead lost?' })
  await user.click(within(lost).getByRole('button', { name: 'Mark as lost' }))
  expect(within(lost).getByText('Tell us why this lead was lost.')).toBeInTheDocument()
  await user.selectOptions(within(lost).getByLabelText('Reason'), 'BUDGET_MISMATCH')
  await user.type(within(lost).getByLabelText('Note (optional)'), 'Wants under 80 L')
  await user.click(within(lost).getByRole('button', { name: 'Mark as lost' }))
  expect(await screen.findByText('Lead marked as lost.')).toBeInTheDocument()
  expect(await screen.findByText("Lost: Budget doesn't match · Wants under 80 L")).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Stage: Lost. Change stage' })).toBeInTheDocument()
})

it('moves a lead to another stage and reports a stale version', async () => {
  const { user } = await openLead('Rahul Srivastava')
  server.use(
    http.patch('*/crm/leads/:id', () =>
      HttpResponse.json({ type: 'about:blank', title: 'Conflict', status: 409, code: 'VERSION_CONFLICT' }, { status: 409 }),
    ),
  )
  await user.click(screen.getByRole('button', { name: 'Stage: New. Change stage' }))
  await user.click(within(await screen.findByRole('dialog', { name: 'Move to' })).getByRole('button', { name: 'Contacted' }))
  expect(await screen.findByText('This lead changed elsewhere. Reloaded with the latest details.')).toBeInTheDocument()
  server.resetHandlers()
  await user.click(screen.getByRole('button', { name: 'Stage: New. Change stage' }))
  await user.click(within(await screen.findByRole('dialog', { name: 'Move to' })).getByRole('button', { name: 'Contacted' }))
  expect(await screen.findByRole('button', { name: 'Stage: Contacted. Change stage' })).toBeInTheDocument()
})

it('links a duplicate manual lead to the existing lead', async () => {
  const { user } = await openAsBroker('/crm/leads/new')
  await user.type(await screen.findByLabelText('Name'), 'Rahul S')
  await user.type(screen.getByLabelText('Mobile number'), '9876543210')
  await user.click(screen.getByRole('button', { name: 'Referral' }))
  await user.selectOptions(screen.getByLabelText('City'), await screen.findByRole('option', { name: 'Lucknow' }))
  await user.click(screen.getByRole('button', { name: 'Save lead' }))
  expect(await screen.findByText('You already have a lead for this number.')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Open existing lead ›' }).getAttribute('href')).toMatch(/^\/crm\/leads\/01JMOCKLEAD/)
})

it('creates a manual lead', async () => {
  const { user, router } = await openAsBroker('/crm/leads/new')
  await user.type(await screen.findByLabelText('Name'), 'Kiran Rao')
  await user.type(screen.getByLabelText('Mobile number'), '9000011111')
  await user.selectOptions(screen.getByLabelText('City'), await screen.findByRole('option', { name: 'Lucknow' }))
  await user.click(screen.getByRole('button', { name: '2' }))
  await user.click(screen.getByRole('button', { name: 'Save lead' }))
  expect(await screen.findByRole('heading', { level: 1, name: 'Kiran Rao' })).toBeInTheDocument()
  expect(router.state.location.pathname).toMatch(/^\/crm\/leads\/01JMOCKLEAD/)
})

it('completes a follow-up and schedules the next one', async () => {
  const { user } = await openLead('Rahul Srivastava')
  await user.click(screen.getByRole('button', { name: '✓ Done' }))
  const done = await screen.findByRole('dialog', { name: 'Follow-up done' })
  await user.type(within(done).getByLabelText('How did it go? (optional)'), 'Will visit on Sunday')
  await user.click(within(done).getByRole('button', { name: 'Mark done' }))
  expect(await screen.findByText('Follow-up done.')).toBeInTheDocument()
  const next = await screen.findByRole('dialog', { name: 'Schedule the next one?' })
  await user.click(within(next).getByRole('button', { name: 'Schedule' }))
  expect(within(next).getByText('Pick a date and time.')).toBeInTheDocument()
  await user.click(within(next).getByRole('button', { name: 'Tomorrow 10 AM' }))
  await user.click(within(next).getByRole('button', { name: 'Schedule' }))
  expect(await screen.findByText('Follow-up scheduled.')).toBeInTheDocument()
  expect(await screen.findByText('Tomorrow, 10:00 AM', { selector: 'time' })).toBeInTheDocument()
  expect(await screen.findByText((_, el) => el?.tagName === 'LI' && /Done · Will visit on Sunday/.test(el.textContent ?? ''))).toBeInTheDocument()
})

it('retries a concurrent follow-up update once, then shows a toast', async () => {
  let calls = 0
  server.use(
    http.patch('*/crm/follow-ups/:id', () => {
      calls++
      return HttpResponse.json({ type: 'about:blank', title: 'Conflict', status: 409, code: 'CONCURRENT_UPDATE' }, { status: 409 })
    }),
  )
  const { user } = await openLead('Rahul Srivastava')
  await user.click(screen.getByRole('button', { name: 'Cancel follow-up' }))
  await user.click(within(await screen.findByRole('dialog', { name: 'Cancel this follow-up?' })).getByRole('button', { name: 'Cancel follow-up' }))
  expect(await screen.findByText('Someone updated this at the same moment. Please try again.')).toBeInTheDocument()
  expect(calls).toBe(2)
})

it('completes a site visit with a rating', async () => {
  let body: Record<string, unknown> | undefined
  server.events.on('request:start', async ({ request }) => {
    if (request.method === 'PATCH' && request.url.includes('/crm/site-visits/')) body = (await request.clone().json()) as Record<string, unknown>
  })
  const { user } = await openLead('Priya Mishra')
  await user.click(screen.getByRole('button', { name: 'Mark visit with Priya Mishra completed' }))
  const sheet = await screen.findByRole('dialog', { name: 'Visit completed' })
  await user.click(within(sheet).getByRole('radio', { name: '4 of 5' }))
  await user.type(within(sheet).getByLabelText('Outcome (optional)'), 'Liked the balcony')
  await user.click(within(sheet).getByRole('button', { name: 'Save' }))
  expect(await screen.findByText('Visit marked completed.')).toBeInTheDocument()
  expect(await screen.findByText('Buyer interest: 4 of 5')).toBeInTheDocument()
  expect(body).toEqual({ status: 'COMPLETED', outcomeNote: 'Liked the balcony', feedbackRating: 4 })
  server.events.removeAllListeners()
})

it('logs a call and offers "How did it go?"', async () => {
  const posts: string[] = []
  server.events.on('request:start', async ({ request }) => {
    if (request.method === 'POST' && request.url.includes('/activities')) posts.push(((await request.clone().json()) as { type: string }).type)
  })
  const { user } = await openLead('Sana Khan')
  const bar = screen.getAllByRole('button', { name: 'Call Sana Khan' })
  await user.click(bar[bar.length - 1]!)
  const sheet = await screen.findByRole('dialog', { name: 'Call with Sana Khan' }, { timeout: 4000 })
  expect(within(sheet).getByRole('checkbox', { name: 'Mark as Contacted' })).toBeChecked()
  await user.click(within(sheet).getByRole('button', { name: 'Save' }))
  expect(await screen.findByRole('button', { name: 'Stage: Contacted. Change stage' })).toBeInTheDocument()
  expect(posts).toContain('CALL')
  server.events.removeAllListeners()
})

it('retries a concurrent lead update once (any CRM write)', async () => {
  let calls = 0
  server.use(
    http.patch('*/crm/leads/:id', () => {
      calls++
      return calls === 1
        ? HttpResponse.json({ type: 'about:blank', title: 'Conflict', status: 409, code: 'CONCURRENT_UPDATE' }, { status: 409 })
        : undefined
    }),
  )
  const { user } = await openLead('Rahul Srivastava')
  await user.click(screen.getByRole('button', { name: 'Stage: New. Change stage' }))
  await user.click(within(await screen.findByRole('dialog', { name: 'Move to' })).getByRole('button', { name: 'Contacted' }))
  expect(await screen.findByText('Stage updated.')).toBeInTheDocument()
  expect(calls).toBe(2)
})

it('closes the visit menu on Escape and returns focus to its trigger', async () => {
  const { user } = await openLead('Priya Mishra')
  const trigger = screen.getByRole('button', { name: 'More actions for visit with Priya Mishra' })
  await user.click(trigger)
  expect(screen.getByRole('button', { name: 'No-show' })).toBeInTheDocument()
  await user.keyboard('{Escape}')
  expect(screen.queryByRole('button', { name: 'No-show' })).not.toBeInTheDocument()
  expect(trigger).toHaveFocus()
  await user.click(trigger)
  await user.click(screen.getByRole('heading', { level: 1, name: 'Priya Mishra' }))
  expect(screen.queryByRole('button', { name: 'No-show' })).not.toBeInTheDocument()
})
