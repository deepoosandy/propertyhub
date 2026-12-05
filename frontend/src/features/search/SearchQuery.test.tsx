import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { server } from '@/mocks/node'
import { renderRoute } from '@/test/render'

function captureSearches() {
  const urls: URL[] = []
  server.events.on('request:start', ({ request }) => {
    const url = new URL(request.url)
    if (request.method === 'GET' && url.pathname.endsWith('/properties')) urls.push(url)
  })
  return urls
}

it('sends every URL filter to GET /properties with the contract names and list style', async () => {
  const urls = captureSearches()
  renderRoute(
    '/lucknow/search?transactionType=SALE&propertyTypes=APARTMENT,VILLA&localities=gomti-nagar,aliganj&bedrooms=2,3' +
      '&minPrice=2000000&maxPrice=9000000&minAreaSqft=500&maxAreaSqft=2000&furnishing=FURNISHED&posterType=OWNER&q=park&sort=PRICE_ASC',
  )
  await screen.findByRole('heading', { name: 'Properties in Lucknow' })
  await waitFor(() => expect(urls.length).toBeGreaterThan(0))
  const sent: Record<string, string> = {}
  urls[0]!.searchParams.forEach((v, k) => (sent[k] = v))
  expect(sent).toEqual({
    city: 'lucknow',
    transactionType: 'SALE',
    propertyTypes: 'APARTMENT,VILLA',
    localities: 'gomti-nagar,aliganj',
    bedrooms: '2,3',
    minPrice: '2000000',
    maxPrice: '9000000',
    minAreaSqft: '500',
    maxAreaSqft: '2000',
    furnishing: 'FURNISHED',
    posterType: 'OWNER',
    q: 'park',
    sort: 'PRICE_ASC',
    page: '0',
    size: '20',
  })
})

it('filter controls update the URL and the next request', async () => {
  const urls = captureSearches()
  const user = userEvent.setup()
  const { router } = renderRoute('/lucknow/search')
  const panel = await screen.findByRole('complementary', { name: 'Filters' })
  await user.click(within(panel).getByRole('button', { name: '2 BHK' }))
  await user.type(within(panel).getByLabelText('Keyword'), 'corner{Enter}')
  await user.selectOptions(screen.getByLabelText('Sort by'), 'NEWEST')
  await waitFor(() => expect(router.state.location.search).toBe('?bedrooms=2&q=corner&sort=NEWEST'))
  await waitFor(() => expect(urls.at(-1)?.searchParams.get('sort')).toBe('NEWEST'))
  const last = urls.at(-1)!.searchParams
  expect([last.get('bedrooms'), last.get('q'), last.get('city')]).toEqual(['2', 'corner', 'lucknow'])
})

it('explains INVALID_RANGE (mock checks min > max like the backend)', async () => {
  renderRoute('/lucknow/search?minPrice=9000000&maxPrice=100')
  expect(await screen.findByText('The minimum is higher than the maximum. Adjust the budget or area range.')).toBeInTheDocument()
})

it('matches q against the description too, and rejects bad paging with readable errors', async () => {
  // Every mock description mentions "registry"; no title does.
  renderRoute('/lucknow/search?q=registry')
  expect(await screen.findByText(/\d+ properties found/)).toBeInTheDocument()
  expect(screen.queryByText('No properties match these filters')).not.toBeInTheDocument()

  const res = await fetch('http://localhost:3000/api/v1/properties?city=lucknow&size=51&sort=CHEAPEST')
  const body = (await res.json()) as { code: string; errors: Array<{ field: string }> }
  expect([res.status, body.code, body.errors.map((e) => e.field).sort()]).toEqual([400, 'VALIDATION_FAILED', ['size', 'sort']])
})
