import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderRoute } from '@/test/render'

it('shows header links and bottom tabs; Saved asks anonymous users to log in', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/')
  // Header (desktop) + bottom bar (mobile) are both in the DOM; CSS decides which shows.
  expect(await screen.findByRole('link', { name: 'Buy' })).toHaveAttribute('href', '/lucknow/search?transactionType=SALE')
  expect(await screen.findByRole('link', { name: 'Login' })).toHaveAttribute('href', '/login?next=%2F')
  await user.click(screen.getByRole('link', { name: 'Saved' }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/shortlist'))
  expect(await screen.findByText('Log in to see your saved properties')).toBeInTheDocument()
})

it('hides the bottom tab bar on property details', async () => {
  renderRoute('/lucknow/gomti-nagar/property/x-NOPE')
  await screen.findByText('This listing is no longer available')
  expect(screen.queryByRole('link', { name: 'Saved' })).not.toBeInTheDocument()
})

it('switching to Commercial tab on search sets commercial types without extra chips', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/lucknow/search?transactionType=SALE')
  await user.click(await screen.findByRole('tab', { name: 'Commercial' }))
  await waitFor(() =>
    expect(router.state.location.search).toBe('?propertyTypes=SHOP%2COFFICE%2CWAREHOUSE%2CSHOWROOM'),
  )
  expect(screen.queryByRole('button', { name: /Remove filter Shop/ })).not.toBeInTheDocument()
})
