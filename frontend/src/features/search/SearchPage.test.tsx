import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { renderRoute } from '@/test/render'

it('lists properties for the city and loads more', async () => {
  renderRoute('/lucknow/search')
  expect(await screen.findByText(/\d+ properties/)).toBeInTheDocument()
  const first = screen.getAllByRole('article')
  expect(first).toHaveLength(20)
  await userEvent.click(screen.getByRole('button', { name: 'Load more' }))
  await waitFor(() => expect(screen.getAllByRole('article').length).toBeGreaterThan(20))
  expect(screen.queryByRole('button', { name: 'Load more' })).not.toBeInTheDocument()
})

it('applies a filter from the URL and removes it via its chip', async () => {
  const { router } = renderRoute('/lucknow/search?transactionType=SALE&bedrooms=2')
  const chip = await screen.findByRole('button', { name: /Remove filter 2 BHK/ })
  for (const card of await screen.findAllByRole('article')) {
    expect(within(card).getByText(/2 BHK/, { selector: 'p' })).toBeInTheDocument()
  }
  await userEvent.click(chip)
  expect(router.state.location.search).toBe('?transactionType=SALE')
})

it('shows empty state when nothing matches', async () => {
  renderRoute('/lucknow/search?q=zzzz')
  expect(await screen.findByText('No properties match these filters')).toBeInTheDocument()
})

it('shows error state with retry on server error', async () => {
  server.use(http.get('*/properties', () => HttpResponse.json({ code: 'X', status: 500 }, { status: 500 })))
  renderRoute('/lucknow/search')
  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
  expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
})

it('shows city-not-available for unknown city', async () => {
  renderRoute('/atlantis/search')
  expect(await screen.findByText('City not available')).toBeInTheDocument()
})
