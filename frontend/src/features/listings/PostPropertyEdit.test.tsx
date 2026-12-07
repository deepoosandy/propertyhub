import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { properties } from '@/mocks/data'
import { server } from '@/mocks/node'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

const rejected = () => properties.find((p) => p.title === 'Two bedroom flat near Aashiana park')!
const problem = (status: number, code: string) =>
  HttpResponse.json({ type: 'about:blank', title: code, status, code }, { status })

async function editToPhotos(user: ReturnType<typeof userEvent.setup>) {
  renderRoute(`/post-property/${rejected().id}`)
  await loginAs(user)
  expect(await screen.findByRole('heading', { name: 'Edit your listing' })).toBeInTheDocument()
  expect(screen.getByText('Not approved: Poor or missing photos')).toBeInTheDocument()
  for (let i = 0; i < 3; i++) await user.click(await screen.findByRole('button', { name: 'Next →' }))
  await user.click(await screen.findByRole('button', { name: 'Save & continue' }))
  await screen.findByLabelText('Add photos')
}

it('uploads a photo via POST /media, sets ordered media with one cover, then resubmits', async () => {
  server.use(
    http.post('*/media', () =>
      HttpResponse.json({ id: 'mock-media-new', urls: { thumb: 'data:,', card: 'data:,', large: 'data:,' } }, { status: 201 }),
    ),
  )
  const bodies: Record<string, unknown> = {}
  server.events.on('request:start', async ({ request }) => {
    const path = new URL(request.url).pathname
    if (request.method === 'PUT' && path.endsWith('/media')) bodies.media = await request.clone().json()
    if (request.method === 'POST' && path.endsWith('/submit')) bodies.submit = true
  })
  const user = userEvent.setup()
  await editToPhotos(user)
  const existing = rejected().images!.length
  await user.upload(screen.getByLabelText('Add photos'), new File([new Uint8Array([1, 2, 3])], 'hall.jpg', { type: 'image/jpeg' }))
  expect(await screen.findByAltText(`Photo ${existing + 1}`)).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Next →' }))

  await user.click(await screen.findByRole('button', { name: 'Resubmit for review' }))
  expect(await screen.findByText('Sent for review 🎉')).toBeInTheDocument()
  const items = (bodies.media as { items: Array<{ mediaId: string; isCover: boolean }> }).items
  expect(items).toHaveLength(existing + 1)
  expect(items.at(-1)).toEqual({ mediaId: 'mock-media-new', isCover: false })
  expect(items.filter((i) => i.isCover)).toHaveLength(1)
  expect(bodies.submit).toBe(true)
  await waitFor(() => expect(properties.find((p) => p.id === rejected().id)?.status).toBe('PENDING_REVIEW'))
})

it('shows the owner free-limit message when submit is refused', async () => {
  server.use(http.post('*/properties/:id/submit', () => problem(409, 'LISTING_LIMIT_REACHED')))
  const user = userEvent.setup()
  await editToPhotos(user)
  await user.click(screen.getByRole('button', { name: 'Next →' }))
  await user.click(await screen.findByRole('button', { name: 'Resubmit for review' }))
  expect(await screen.findByRole('alert')).toHaveTextContent("You've reached your plan's limit of active listings.")
})

it('maps the broker-not-verified error on save', async () => {
  server.use(http.put('*/properties/:id', () => problem(403, 'BROKER_NOT_VERIFIED')))
  const user = userEvent.setup()
  renderRoute(`/post-property/${rejected().id}`)
  await loginAs(user)
  for (let i = 0; i < 3; i++) await user.click(await screen.findByRole('button', { name: 'Next →' }))
  await user.click(await screen.findByRole('button', { name: 'Save & continue' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Your broker profile is awaiting verification.')
})

it('maps media upload errors per file', async () => {
  server.use(http.post('*/media', () => problem(415, 'MEDIA_UNSUPPORTED_TYPE')))
  const user = userEvent.setup()
  await editToPhotos(user)
  await user.upload(screen.getByLabelText('Add photos'), new File(['x'], 'scan.png', { type: 'image/png' }))
  expect(await screen.findByText('scan.png: use JPG, PNG or WebP (HEIC is not supported).')).toBeInTheDocument()
})
