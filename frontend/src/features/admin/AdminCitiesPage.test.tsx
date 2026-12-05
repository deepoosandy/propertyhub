import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const ADMIN = '9999900000'

async function openAsAdmin() {
  const user = userEvent.setup()
  renderRoute('/admin/cities')
  await loginAs(user, ADMIN, 'Admin User')
  await screen.findByRole('heading', { name: 'Cities & localities' })
  return user
}

it('lists cities with locality counts and shows localities of the selected city', async () => {
  const user = await openAsAdmin()
  const lucknow = await screen.findByRole('button', { name: /Lucknow/ })
  expect(lucknow).toHaveTextContent('Uttar Pradesh · 9 of 9 localities active')
  expect(screen.getByRole('switch', { name: 'Balrampur active' })).toHaveAttribute('aria-checked', 'true')
  expect(screen.getByRole('link', { name: 'Admin' })).toHaveAttribute('href', '/admin/moderation')

  await user.click(lucknow)
  expect(await screen.findByRole('switch', { name: 'Hazratganj active' })).toBeInTheDocument()
  await user.type(screen.getByLabelText('Filter localities'), 'gomti')
  expect(screen.getByRole('switch', { name: 'Gomti Nagar active' })).toBeInTheDocument()
  expect(screen.queryByRole('switch', { name: 'Hazratganj active' })).not.toBeInTheDocument()
})

it('toggles a city and a locality, updating counts and the disabled-city note', async () => {
  const user = await openAsAdmin()
  await user.click(await screen.findByRole('button', { name: /Lucknow/ }))
  const hazratganj = await screen.findByRole('switch', { name: 'Hazratganj active' })
  await user.click(hazratganj)
  expect(hazratganj).toHaveAttribute('aria-checked', 'false')
  await waitFor(() => expect(screen.getByRole('button', { name: /Lucknow/ })).toHaveTextContent('8 of 9 localities active'))

  const city = screen.getByRole('switch', { name: 'Lucknow active' })
  await user.click(city)
  expect(city).toHaveAttribute('aria-checked', 'false')
  expect(await screen.findByRole('note')).toHaveTextContent('Lucknow is disabled')
  await waitFor(() => expect(within(screen.getByRole('button', { name: /Lucknow/ })).getByText('Inactive')).toBeInTheDocument())
})

it('rolls back an optimistic toggle and shows an error when the update fails', async () => {
  const user = await openAsAdmin()
  server.use(
    http.patch('/api/v1/admin/cities/:citySlug', () =>
      HttpResponse.json({ type: 'about:blank', title: 'Boom', status: 500 }, { status: 500 }),
    ),
  )
  const sw = await screen.findByRole('switch', { name: 'Balrampur active' })
  await user.click(sw)
  expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't update Balrampur.")
  expect(screen.getByRole('switch', { name: 'Balrampur active' })).toHaveAttribute('aria-checked', 'true')
})

it('blocks non-admin users and hides the Admin link', async () => {
  const user = userEvent.setup()
  renderRoute('/admin/cities')
  await loginAs(user)
  expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
  expect(screen.queryByRole('switch')).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: 'Admin' })).not.toBeInTheDocument()
})
