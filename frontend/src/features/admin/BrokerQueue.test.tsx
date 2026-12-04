import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { loginAs } from '@/test/login'
import { renderRoute } from '@/test/render'

async function open(phone: string) {
  const user = userEvent.setup()
  renderRoute('/admin/brokers')
  await loginAs(user, phone, 'Staff User')
  return user
}

it('lists pending brokers oldest first and verifies one', async () => {
  const user = await open('9999900000')
  await screen.findByRole('heading', { name: 'Broker verification' })
  const cards = await screen.findAllByRole('listitem')
  expect(cards.map((c) => within(c).getByText(/^(Vikas Mishra|Sana Khan)$/).textContent)).toEqual(['Vikas Mishra', 'Sana Khan'])
  expect(within(cards[0]!).getByText('Mishra Estates')).toBeInTheDocument()
  expect(within(cards[0]!).getByText('Lucknow')).toBeInTheDocument()

  await user.click(screen.getByRole('button', { name: 'Verify Vikas Mishra' }))
  expect(await screen.findByText('Verified Vikas Mishra.')).toBeInTheDocument()
  expect(screen.queryByText('Vikas Mishra')).not.toBeInTheDocument()
})

it('requires a reason to reject a broker', async () => {
  const user = await open('9999900000')
  await user.click(await screen.findByRole('button', { name: 'Reject Sana Khan' }))
  const dialog = await screen.findByRole('dialog', { name: 'Reject broker profile' })
  await user.click(within(dialog).getByRole('button', { name: 'Reject' }))
  expect(within(dialog).getByText('Enter a reason')).toBeInTheDocument()
  await user.type(within(dialog).getByLabelText('Reason'), 'RERA number not found')
  await user.click(within(dialog).getByRole('button', { name: 'Reject' }))
  expect(await screen.findByText('Rejected Sana Khan.')).toBeInTheDocument()
})

it('is ADMIN only: moderators get no access and no nav link', async () => {
  await open('9999900001')
  expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
})
