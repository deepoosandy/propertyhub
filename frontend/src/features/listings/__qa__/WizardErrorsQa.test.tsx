import { fireEvent, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const problem = (status: number, code: string) =>
  HttpResponse.json({ type: 'about:blank', title: code, status, code }, { status })

/** Fills steps 1-4 and presses "Save & continue". */
async function fillToSave(user: ReturnType<typeof userEvent.setup>) {
  renderRoute('/post-property')
  await loginAs(user)
  await user.click(await screen.findByRole('button', { name: 'Shop' }))
  await user.selectOptions(screen.getByLabelText('City'), 'lucknow')
  await user.selectOptions(await screen.findByLabelText('Locality'), await screen.findByRole('option', { name: 'Aliganj' }))
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.type(await screen.findByLabelText(/area/i), '400')
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.type(await screen.findByLabelText('Expected price (₹)'), '3500000')
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.type(await screen.findByLabelText('Listing title'), 'QA shop near Aliganj market')
  await user.click(screen.getByRole('button', { name: 'Save & continue' }))
}

it('shows BROKER_NOT_VERIFIED when the draft cannot be created', async () => {
  server.use(http.post('*/properties', () => problem(403, 'BROKER_NOT_VERIFIED')))
  await fillToSave(userEvent.setup())
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Your broker profile is awaiting verification. You can post once our team verifies it.',
  )
})

it('shows LISTING_LIMIT_REACHED when submitting', async () => {
  server.use(http.post('*/properties/:id/submit', () => problem(409, 'LISTING_LIMIT_REACHED')))
  const user = userEvent.setup()
  await fillToSave(user)
  await screen.findByText('Draft saved. You can finish later from My listings.')
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.click(await screen.findByRole('button', { name: 'Submit for review' }))
  expect(await screen.findByRole('alert')).toHaveTextContent("You've reached your plan's limit of active listings.")
})

it('lists per-file upload errors: MEDIA_TOO_LARGE, unsupported type (server and client), oversize client-side', async () => {
  let n = 0
  server.use(
    http.post('*/media', () => (++n === 1 ? problem(413, 'MEDIA_TOO_LARGE') : problem(415, 'MEDIA_UNSUPPORTED_TYPE'))),
  )
  const user = userEvent.setup()
  await fillToSave(user)
  await screen.findByText('Draft saved. You can finish later from My listings.')
  const input = screen.getByLabelText('Add photos')
  await user.upload(input, new File([new Uint8Array([1, 2, 3])], 'huge.jpg', { type: 'image/jpeg' }))
  expect(await screen.findByText('huge.jpg: larger than 10 MB or too many pixels.')).toBeInTheDocument()
  await user.upload(input, new File([new Uint8Array([1, 2, 3])], 'disguised.png', { type: 'image/png' }))
  expect(await screen.findByText('disguised.png: use JPG, PNG or WebP (HEIC is not supported).')).toBeInTheDocument()
  fireEvent.change(input, { target: { files: [new File(['x'], 'photo.heic', { type: 'image/heic' })] } })
  expect(await screen.findByText(/photo.heic: use JPG, PNG or WebP/)).toBeInTheDocument()
  const big = new File([new Uint8Array(10 * 1024 * 1024 + 1)], 'big.jpg', { type: 'image/jpeg' })
  fireEvent.change(input, { target: { files: [big] } })
  expect(await screen.findByText(/big.jpg:/)).toBeInTheDocument()
  expect(n).toBe(2) // client-side checks never hit the server
  expect(screen.getByLabelText('Add photos')).toBeInTheDocument()
})
