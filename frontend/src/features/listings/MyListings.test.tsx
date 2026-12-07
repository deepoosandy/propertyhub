import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

async function openMine() {
  const user = userEvent.setup()
  renderRoute('/account/listings')
  await loginAs(user) // the mock owner of the seeded rejected + expired listings
  await screen.findByRole('heading', { name: 'My listings' })
  return user
}

const row = async (title: string) => (await screen.findByText(title)).closest('li')!

it('shows the rejection reason and note, and resubmits', async () => {
  const user = await openMine()
  const item = await row('Two bedroom flat near Aashiana park')
  expect(within(item).getByText('Rejected')).toBeInTheDocument()
  expect(await within(item).findByText('Not approved: Poor or missing photos')).toBeInTheDocument()
  expect(within(item).getByText(/Photos are blurry/)).toBeInTheDocument()
  expect(within(item).getByRole('link', { name: 'Edit & resubmit' })).toHaveAttribute('href', expect.stringMatching(/^\/post-property\//))

  await user.click(within(item).getByRole('button', { name: 'Resubmit' }))
  expect(await screen.findByText('Sent for review. We usually check listings within a day.')).toBeInTheDocument()
  expect(await within(await row('Two bedroom flat near Aashiana park')).findByText('Under review')).toBeInTheDocument()
})

it('renews an expired listing (back to review) and shows its expiry date', async () => {
  const user = await openMine()
  await user.click(screen.getByRole('tab', { name: 'Expired' }))
  const item = await row('Independent house in Mahanagar colony')
  expect(await within(item).findByText(/Expired on 1 Dec 2026/)).toBeInTheDocument()
  await user.click(within(item).getByRole('button', { name: 'Renew' }))
  expect(await screen.findByText('Renewal sent for review. It goes live again once approved.')).toBeInTheDocument()
  expect(await screen.findByText('Nothing here')).toBeInTheDocument()
  await user.click(screen.getByRole('tab', { name: 'Under review' }))
  expect(await within(await row('Independent house in Mahanagar colony')).findByText('Under review')).toBeInTheDocument()
})

it('enforces the owner free limit: renewing while another listing is under review is refused', async () => {
  const user = await openMine()
  await user.click(within(await row('Two bedroom flat near Aashiana park')).getByRole('button', { name: 'Resubmit' }))
  await screen.findByText('Sent for review. We usually check listings within a day.')
  await user.click(within(await row('Independent house in Mahanagar colony')).getByRole('button', { name: 'Renew' }))
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent("You've reached your plan's limit of 1 active listing.")
  expect(within(alert).getByRole('link', { name: 'See plans' })).toHaveAttribute('href', '/pricing')
})
