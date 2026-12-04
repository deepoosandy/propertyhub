import { screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { renderRoute } from '@/test/render'

it('shows the fields from a VALIDATION_FAILED errors[] list with a retry', async () => {
  server.use(
    http.get('*/properties', () =>
      HttpResponse.json(
        {
          type: 'about:blank',
          title: 'Bad Request',
          status: 400,
          code: 'VALIDATION_FAILED',
          errors: [
            { field: 'page', code: 'MAX_RESULT_WINDOW', message: 'page * size must not exceed 10000' },
            { field: 'bedrooms', code: 'TYPE_MISMATCH', message: 'Invalid value' },
          ],
        },
        { status: 400 },
      ),
    ),
  )
  renderRoute('/lucknow/search?page=900&bedrooms=x')
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent("That's too far down the list. Narrow your filters to see more. Bedrooms has an invalid value.")
  expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
})

it('INVALID_RANGE wins over the generic 400 text', async () => {
  server.use(
    http.get('*/properties', () =>
      HttpResponse.json({ type: 'about:blank', title: 'Bad', status: 400, code: 'INVALID_RANGE' }, { status: 400 }),
    ),
  )
  renderRoute('/lucknow/search?minAreaSqft=5000&maxAreaSqft=10')
  expect(await screen.findByRole('alert')).toHaveTextContent('The minimum is higher than the maximum.')
})
