import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'
import { targetPath } from './targets'

it('shows the unread count, marks an item read and sends an owner to Enquiries received', async () => {
  const user = userEvent.setup()
  const { router } = renderRoute('/account')
  await loginAs(user)
  const bell = await screen.findByRole('button', { name: 'Notifications, 1 unread' })
  await user.click(bell)
  const panel = await screen.findByRole('region', { name: 'Notifications' })
  await user.click(await within(panel).findByRole('button', { name: /New enquiry/ }))
  await waitFor(() => expect(router.state.location.pathname).toBe('/me/enquiries/received'))
  expect(await screen.findByRole('button', { name: 'Notifications' })).toBeInTheDocument()
})

it('marks all read from the notifications page', async () => {
  const user = userEvent.setup()
  renderRoute('/notifications')
  await loginAs(user)
  await user.click(await screen.findByRole('button', { name: 'Mark all read' }))
  await waitFor(() => expect(screen.getByRole('button', { name: 'Mark all read' })).toBeDisabled())
  expect(screen.getByRole('button', { name: 'Notifications' })).toBeInTheDocument()
})

it('maps every target type to a route', () => {
  const id = '01JXXXXXXXXXXXXXXXXXXXXXXX'
  expect(targetPath({ type: 'LEAD', publicId: id }, true)).toBe(`/crm/leads/${id}`)
  expect(targetPath({ type: 'LEAD', publicId: id }, false)).toBe('/me/enquiries/received')
  expect(targetPath({ type: 'FOLLOW_UP', publicId: id }, true)).toBe('/crm')
  expect(targetPath({ type: 'SITE_VISIT', publicId: id }, true)).toBe('/crm/visits')
  expect(targetPath({ type: 'ENQUIRY', publicId: id }, false)).toBe('/me/enquiries/sent')
  expect(targetPath(undefined, true)).toBeUndefined()
})
