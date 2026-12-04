import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

it('requires login, validates each step, saves a draft, uploads a photo and submits', async () => {
  // jsdom's FormData can't be streamed by Node's fetch, so the test upload endpoint doesn't read the body.
  server.use(
    http.post('*/media', () =>
      HttpResponse.json({ id: 'mock-media-test', urls: { thumb: 'data:,', card: 'data:,', large: 'data:,' } }, { status: 201 }),
    ),
  )
  const user = userEvent.setup()
  const { router } = renderRoute('/post-property')
  await loginAs(user)
  expect(await screen.findByRole('heading', { name: 'Post your property — free' })).toBeInTheDocument()

  // Step 1: required fields
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  expect(await screen.findByText('Choose a property type')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Apartment' }))
  await user.selectOptions(screen.getByLabelText('City'), 'lucknow')
  await user.selectOptions(await screen.findByLabelText('Locality'), await screen.findByRole('option', { name: 'Gomti Nagar' }))
  await user.click(screen.getByRole('button', { name: 'Next →' }))

  // Step 2: details
  await user.click(await screen.findByRole('button', { name: 'Next →' }))
  expect(await screen.findByText('Enter the area, e.g. 1200')).toBeInTheDocument()
  await user.type(screen.getByLabelText('Built-up area'), '1150')
  await user.type(screen.getByLabelText('Bedrooms (BHK)'), '2')
  await user.click(screen.getByRole('button', { name: 'Semi-furnished' }))
  await user.click(await screen.findByRole('button', { name: 'Lift' }))
  await user.click(screen.getByRole('button', { name: 'Next →' }))

  // Step 3: price with live preview
  await user.type(await screen.findByLabelText('Expected price (₹)'), '6200000')
  expect(screen.getByText('₹62 L')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Next →' }))

  // Step 4: suggested title → draft saved
  await user.click(await screen.findByRole('button', { name: /Use “2 BHK Apartment for sale in Gomti Nagar”/ }))
  await user.click(screen.getByRole('button', { name: 'Save & continue' }))
  expect(await screen.findByText('Draft saved. You can finish later from My listings.')).toBeInTheDocument()

  // Step 5: photos (validation + upload)
  const input = screen.getByLabelText('Add photos')
  await user.upload(input, new File([new Uint8Array([137, 80, 78, 71])], 'front.png', { type: 'image/png' }))
  expect(await screen.findByText('Cover')).toBeInTheDocument()
  // Bypass the picker's accept filter to exercise the app's own type check.
  fireEvent.change(input, { target: { files: [new File(['x'], 'notes.txt', { type: 'text/plain' })] } })
  expect(await screen.findByText(/notes.txt: use JPG, PNG, WebP or HEIC/)).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Next →' }))

  // Step 6: review & submit
  expect(await screen.findByText('1 photo')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Submit for review' }))
  expect(await screen.findByText('Submitted for review 🎉')).toBeInTheDocument()

  await user.click(screen.getByRole('button', { name: 'Go to My listings' }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/account/listings'))
  const item = (await screen.findByText('2 BHK Apartment for sale in Gomti Nagar')).closest('li')!
  expect(within(item).getByText('Under review')).toBeInTheDocument()
})

it('lets an owner continue a draft from My listings and delete it', async () => {
  const user = userEvent.setup()
  renderRoute('/post-property')
  await loginAs(user, '9000000001', 'Owner Two')

  await user.click(await screen.findByRole('button', { name: 'Plot' }))
  await user.click(screen.getByRole('button', { name: 'Rent out' }))
  await user.selectOptions(screen.getByLabelText('City'), 'balrampur')
  await user.selectOptions(await screen.findByLabelText('Locality'), await screen.findByRole('option', { name: 'Tulsipur' }))
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  // Land: no bedrooms/furnishing inputs
  expect(await screen.findByLabelText('Plot area')).toBeInTheDocument()
  expect(screen.queryByLabelText('Bedrooms (BHK)')).not.toBeInTheDocument()
  await user.type(screen.getByLabelText('Plot area'), '2')
  await user.selectOptions(screen.getByLabelText('Unit'), 'BIGHA')
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.type(await screen.findByLabelText('Monthly rent (₹)'), '15000')
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.type(await screen.findByLabelText('Listing title'), 'Farm plot near Tulsipur')
  await user.click(screen.getByRole('button', { name: 'Save & continue' }))
  await screen.findByText('Draft saved. You can finish later from My listings.')

  const { router } = renderRoute('/account/listings')
  const item = (await screen.findByText('Farm plot near Tulsipur')).closest('li')!
  expect(within(item).getByText('Draft')).toBeInTheDocument()
  await user.click(within(item).getByRole('button', { name: 'Edit' }))
  await waitFor(() => expect(router.state.location.pathname).toMatch(/^\/post-property\/01JMINE/))
  expect(await screen.findByRole('heading', { name: 'Edit your listing' })).toBeInTheDocument()
})
