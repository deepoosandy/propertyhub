import { screen } from '@testing-library/react'
import type userEvent from '@testing-library/user-event'
import { MOCK_OTP } from '@/mocks/auth'

/** Completes the OTP login page (expects to be on /login). */
export async function loginAs(user: ReturnType<typeof userEvent.setup>, phone = '9876543210', name = 'Asha Verma') {
  await user.type(await screen.findByLabelText('Mobile number'), phone)
  await user.click(screen.getByRole('button', { name: 'Get OTP' }))
  await user.type(await screen.findByLabelText('Digit 1'), MOCK_OTP)
  await user.click(screen.getByRole('button', { name: 'Verify & continue' }))
  await user.type(await screen.findByLabelText('Your name'), name)
  await user.click(screen.getByRole('button', { name: 'Continue' }))
}

/** OTP login for a mock user that already has a name (e.g. the mock broker +919999900002). */
export async function loginNamed(user: ReturnType<typeof userEvent.setup>, phone: string) {
  await user.type(await screen.findByLabelText('Mobile number'), phone)
  await user.click(screen.getByRole('button', { name: 'Get OTP' }))
  await user.type(await screen.findByLabelText('Digit 1'), MOCK_OTP)
  await user.click(screen.getByRole('button', { name: 'Verify & continue' }))
}
