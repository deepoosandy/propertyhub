import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { seedMockUser } from '@/mocks/auth'
import { server } from '@/mocks/node'
import { loginAs, loginNamed } from '@/test/login'
import { renderRoute } from '@/test/render'

afterEach(() => server.events.removeAllListeners())

const BROKER = '9999900002'
const section = () => screen.findByRole('region', { name: 'Broker profile' })

it('lets an owner become a broker after confirming, then refetches /me', async () => {
  let putBody: unknown
  server.events.on('request:start', async ({ request }) => {
    if (request.method === 'PUT' && request.url.endsWith('/me/broker-profile')) putBody = await request.clone().json()
  })
  const user = userEvent.setup()
  renderRoute('/account')
  await loginAs(user)
  const box = await section()
  expect(screen.queryByRole('link', { name: /Broker CRM/ })).not.toBeInTheDocument()
  await user.click(within(box).getByRole('button', { name: 'Become a broker' }))

  // Validation: a city is required, years must be a whole number.
  await user.type(within(box).getByLabelText('Years of experience'), '2.5')
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  expect(await within(box).findByText('Pick at least one city.')).toBeInTheDocument()
  expect(within(box).getByText('Enter whole years, like 5')).toBeInTheDocument()
  expect(screen.queryByRole('dialog', { name: 'Apply as a broker?' })).not.toBeInTheDocument()

  await user.click(await within(box).findByRole('button', { name: 'Lucknow' }))
  await user.clear(within(box).getByLabelText('Years of experience'))
  await user.type(within(box).getByLabelText('Years of experience'), '6')
  await user.type(within(box).getByLabelText('Agency name'), 'Verma Realty')
  await user.type(within(box).getByLabelText('About you'), 'Hello')
  expect(within(box).getByText('5/1000')).toBeInTheDocument()
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))

  const dialog = await screen.findByRole('dialog', { name: 'Apply as a broker?' })
  expect(dialog).toHaveTextContent("Until an admin verifies you, you can't post or renew listings (your live listings stay live).")
  await user.click(within(dialog).getByRole('button', { name: 'Yes, apply' }))

  expect(await within(box).findByRole('status')).toHaveTextContent("Broker profile saved. It's under review now.")
  expect(within(box).getByText('Under review')).toBeInTheDocument()
  expect(within(box).getByText('Verma Realty')).toBeInTheDocument()
  expect(within(box).getByText('Lucknow')).toBeInTheDocument()
  expect(putBody).toEqual({ operatingCities: ['lucknow'], agencyName: 'Verma Realty', yearsExperience: 6, bio: 'Hello' })
  // /me was refetched: the account now has the BROKER role.
  expect(await screen.findByRole('link', { name: /Broker CRM/ })).toHaveAttribute('href', '/crm')
})

it('does not save when the confirm step is cancelled', async () => {
  let puts = 0
  server.events.on('request:start', ({ request }) => {
    if (request.method === 'PUT') puts += 1
  })
  const user = userEvent.setup()
  renderRoute('/account')
  await loginAs(user)
  const box = await section()
  await user.click(within(box).getByRole('button', { name: 'Become a broker' }))
  await user.click(await within(box).findByRole('button', { name: 'Balrampur' }))
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  const dialog = await screen.findByRole('dialog', { name: 'Apply as a broker?' })
  await user.click(within(dialog).getByRole('button', { name: 'Cancel' }))
  await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Apply as a broker?' })).not.toBeInTheDocument())
  expect(puts).toBe(0)
  expect(within(box).getByRole('button', { name: 'Save broker profile' })).toBeInTheDocument()
})

it('lets a verified broker edit without the confirm step and keeps the returned status', async () => {
  const user = userEvent.setup()
  renderRoute('/account')
  await loginNamed(user, BROKER)
  const box = await section()
  expect(within(box).getByText('Verified')).toBeInTheDocument()
  await user.click(within(box).getByRole('button', { name: 'Edit broker profile' }))
  const agency = within(box).getByLabelText('Agency name')
  expect(agency).toHaveValue('Awadh Properties')
  expect(within(box).getByRole('button', { name: 'Balrampur' })).toHaveAttribute('aria-pressed', 'true')
  await user.clear(agency)
  await user.type(agency, 'Awadh Homes')
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  expect(await within(box).findByRole('status')).toHaveTextContent(/^Broker profile saved\.$/)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(within(box).getByText('Verified')).toBeInTheDocument()
  expect(within(box).getByText('Awadh Homes')).toBeInTheDocument()
})

it('maps server field errors and UNKNOWN_CITY onto the form', async () => {
  let call = 0
  server.use(
    http.put('*/me/broker-profile', () => {
      call += 1
      if (call === 1)
        return HttpResponse.json(
          {
            type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED',
            errors: [{ field: 'reraNumber', code: 'SIZE' }, { field: 'operatingCities[0]', code: 'NOT_BLANK' }],
          },
          { status: 400 },
        )
      if (call === 2) return HttpResponse.json({ type: 'about:blank', title: 'Unknown city', status: 400, code: 'UNKNOWN_CITY' }, { status: 400 })
      return HttpResponse.json({ type: 'about:blank', title: 'Boom', status: 500, code: 'INTERNAL' }, { status: 500 })
    }),
  )
  const user = userEvent.setup()
  renderRoute('/account')
  await loginNamed(user, BROKER)
  const box = await section()
  await user.click(within(box).getByRole('button', { name: 'Edit broker profile' }))
  const saveBtn = within(box).getByRole('button', { name: 'Save broker profile' })
  await user.click(saveBtn)
  expect(await within(box).findByText('RERA number is too short or too long.')).toBeInTheDocument()
  expect(within(box).getByText("Cities can't be empty.")).toBeInTheDocument()
  await user.click(saveBtn)
  expect(await within(box).findByText("One of these cities isn't available any more. Pick again.")).toBeInTheDocument()
  await user.click(saveBtn)
  expect(await within(box).findByRole('alert')).toHaveTextContent('Something went wrong on our side. Please try again.')
})

it('lets a rejected applicant update and re-apply from /account#broker', async () => {
  seedMockUser({
    id: 'mock-user-3210', phone: '+919876543210', fullName: 'Asha Verma', roles: ['USER'],
    brokerProfile: { agencyName: 'Verma Realty', operatingCities: ['lucknow'], verificationStatus: 'REJECTED' },
  })
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginNamed(user, '9876543210')
  let box = await section()
  expect(within(box).getByText('Not approved')).toBeInTheDocument()
  expect(within(box).getByText('Your broker profile was not approved. Update it and save to apply again.')).toBeInTheDocument()
  expect(within(box).getByRole('button', { name: 'Update and re-apply' })).toBeInTheDocument()

  await act(() => router.navigate('/'))
  await act(() => router.navigate('/account#broker'))
  box = await section()
  // The hash opens the form straight away, pre-filled.
  expect(within(box).getByLabelText('Agency name')).toHaveValue('Verma Realty')
  await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
  await user.click(within(await screen.findByRole('dialog', { name: 'Apply as a broker?' })).getByRole('button', { name: 'Yes, apply' }))
  expect(await within(box).findByRole('status')).toHaveTextContent("It's under review now.")
  expect(within(box).getByText('Under review')).toBeInTheDocument()
  expect(await screen.findByRole('link', { name: /Broker CRM/ })).toBeInTheDocument()
})

describe('fix round 1', () => {
  const original = Element.prototype.scrollIntoView
  afterEach(() => {
    Element.prototype.scrollIntoView = original
  })

  it('treats the save as done when the /me refresh fails', async () => {
    let putDone = false
    let failed = 0
    server.events.on('response:mocked', ({ request }) => {
      if (request.method === 'PUT') putDone = true
    })
    server.use(
      http.get('*/me', () => {
        if (!putDone || failed > 0) return undefined
        failed += 1
        return HttpResponse.json({ type: 'about:blank', title: 'Boom', status: 500, code: 'INTERNAL' }, { status: 500 })
      }),
    )
    const user = userEvent.setup()
    renderRoute('/account')
    await loginNamed(user, BROKER)
    const box = await section()
    await user.click(within(box).getByRole('button', { name: 'Edit broker profile' }))
    await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
    expect(await within(box).findByRole('status')).toHaveTextContent('Broker profile saved.')
    expect(within(box).queryByRole('alert')).not.toBeInTheDocument()
    expect(failed).toBe(1)
  })

  it('shows errors for fields the form lacks in the alert and accepts any whole number of years', async () => {
    let body: { yearsExperience?: number } | undefined
    server.use(
      http.put('*/me/broker-profile', async ({ request }) => {
        body = (await request.json()) as typeof body
        return HttpResponse.json(
          {
            type: 'about:blank', title: 'Validation failed', status: 400, code: 'VALIDATION_FAILED',
            errors: [{ field: 'agencyName', code: 'SIZE' }, { field: 'licenceNumber', code: 'REQUIRED' }],
          },
          { status: 400 },
        )
      }),
    )
    const user = userEvent.setup()
    renderRoute('/account')
    await loginNamed(user, BROKER)
    const box = await section()
    await user.click(within(box).getByRole('button', { name: 'Edit broker profile' }))
    await user.type(within(box).getByLabelText('Years of experience'), '150')
    await user.click(within(box).getByRole('button', { name: 'Save broker profile' }))
    expect(await within(box).findByText('Agency name is too short or too long.')).toBeInTheDocument()
    expect(within(box).getByRole('alert')).toHaveTextContent('Licence number is required.')
    expect(body?.yearsExperience).toBe(150)
  })

  it('announces the bio counter only near the limit', async () => {
    const user = userEvent.setup()
    renderRoute('/account')
    await loginAs(user)
    const box = await section()
    await user.click(within(box).getByRole('button', { name: 'Become a broker' }))
    const bio = within(box).getByLabelText('About you')
    await user.click(bio)
    await user.paste('x'.repeat(900))
    expect(within(box).getByText('900/1000')).toBeInTheDocument()
    expect(within(box).queryByText(/characters left/)).not.toBeInTheDocument()
    await user.paste('x'.repeat(60))
    expect(within(box).getByText('40 characters left')).toBeInTheDocument()
  })

  it('keeps #broker through the login redirect, then scrolls to and focuses the section', async () => {
    const scroll = vi.fn()
    Element.prototype.scrollIntoView = scroll
    const user = userEvent.setup()
    const { router } = renderRoute('/account#broker')
    await waitFor(() => expect(router.state.location.search).toBe(`?next=${encodeURIComponent('/account#broker')}`))
    await loginAs(user)
    const box = await section()
    expect(router.state.location.hash).toBe('#broker')
    expect(await within(box).findByRole('button', { name: 'Save broker profile' })).toBeInTheDocument()
    await waitFor(() => expect(within(box).getByRole('heading', { name: 'Broker profile' })).toHaveFocus())
    expect(scroll).toHaveBeenCalled()
  })

  it('opens and focuses the section on in-app navigation to /account#broker', async () => {
    Element.prototype.scrollIntoView = vi.fn()
    const user = userEvent.setup()
    const { router } = renderRoute('/account')
    await loginAs(user)
    const box = await section()
    expect(within(box).getByRole('button', { name: 'Become a broker' })).toBeInTheDocument()
    await act(() => router.navigate('/account#broker'))
    expect(await within(box).findByRole('button', { name: 'Save broker profile' })).toBeInTheDocument()
    expect(within(box).getByRole('heading', { name: 'Broker profile' })).toHaveFocus()
  })
})
