import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { properties } from '@/mocks/data'
import { propertyPath } from '@/shared/lib/format'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const [first, second] = properties.filter((p) => p.status === 'ACTIVE')

it('saves from details (login first), lists saved items, greys non-active ones and removes', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute(propertyPath(first!))
  await user.click(await screen.findByRole('button', { name: 'Save property' }))
  // Anonymous → login, then back to the listing.
  await loginAs(user)
  await waitFor(() => expect(router.state.location.pathname).toBe(propertyPath(first!)))
  await user.click(await screen.findByRole('button', { name: 'Save property' }))
  await waitFor(() => expect(screen.getByRole('button', { name: 'Remove from saved' })).toBeEnabled())
  expect(screen.getByRole('button', { name: 'Remove from saved' })).toHaveAttribute('aria-pressed', 'true')

  await router.navigate(propertyPath(second!))
  await user.click(await screen.findByRole('button', { name: 'Save property' }))
  await waitFor(() => expect(screen.getByRole('button', { name: 'Remove from saved' })).toBeEnabled())
  // The second listing is sold after it was saved: it stays in the list, greyed out.
  properties.find((p) => p.id === second!.id)!.status = 'SOLD'

  await router.navigate('/shortlist')
  expect(await screen.findByRole('heading', { name: 'Saved properties' })).toBeInTheDocument()
  expect(await screen.findByText('2 saved')).toBeInTheDocument()
  const items = screen.getAllByRole('listitem').filter((li) => li.closest('main'))
  const sold = items.find((li) => within(li).queryByText(second!.title!))!
  expect(within(sold).getByText('Sold')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Saved properties, 2' })).toBeInTheDocument()

  await user.click(screen.getByRole('button', { name: `Remove ${first!.title} from saved` }))
  expect(await screen.findByText('1 saved')).toBeInTheDocument()
  expect(screen.queryByText(first!.title!)).not.toBeInTheDocument()
})

it('shows the empty state when nothing is saved', async () => {
  const user = userEvent.setup()
  renderRoute('/login?next=%2Fshortlist')
  await loginAs(user, '9000000002', 'New User')
  expect(await screen.findByText('No saved properties yet')).toBeInTheDocument()
})
