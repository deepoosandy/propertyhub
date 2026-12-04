import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderRoute } from '@/test/render'

it('picks a city from the API and searches a locality via autocomplete', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/')
  const select = await screen.findByLabelText('City')
  expect(screen.getByRole('option', { name: 'Balrampur' })).toBeInTheDocument()
  await user.selectOptions(select, 'lucknow')
  await user.click(screen.getByRole('tab', { name: 'Rent' }))
  await user.type(screen.getByRole('combobox', { name: 'Search locality' }), 'Gom')
  await user.click(await screen.findByRole('button', { name: 'Gomti Nagar' }))
  await user.click(screen.getByRole('button', { name: 'Search' }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/lucknow/search'))
  expect(router.state.location.search).toBe('?transactionType=RENT&localities=gomti-nagar')
})

it('Plot tab presets plot property types', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/')
  await screen.findByLabelText('City')
  await user.click(screen.getByRole('tab', { name: 'Plot' }))
  expect(screen.getByRole('tab', { name: 'Plot' })).toHaveAttribute('aria-selected', 'true')
  await user.click(screen.getByRole('button', { name: 'Search' }))
  await waitFor(() =>
    expect(router.state.location.search).toBe('?transactionType=SALE&propertyTypes=PLOT%2CAGRICULTURAL_LAND'),
  )
})
