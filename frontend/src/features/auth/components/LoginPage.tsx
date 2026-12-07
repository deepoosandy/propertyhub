import { zodResolver } from '@hookform/resolvers/zod'
import { useEffect, useState } from 'react'
import { useForm } from 'react-hook-form'
import { Navigate, useNavigate, useSearchParams } from 'react-router'
import { z } from 'zod'
import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, Input, OtpInput, PhoneInput } from '@/shared/ui'
import { authApi } from '../api'
import { useAuth } from '../AuthContext'
import { APP_NAME } from '@/shared/config/brand'

const OTP_ERRORS = { OTP_INVALID: 'That code is incorrect. Check the SMS and try again.' }
const phoneSchema = z.object({ phone: z.string().regex(/^[6-9]\d{9}$/, 'Enter a valid 10-digit mobile number') })
const nameSchema = z.object({ fullName: z.string().trim().min(2, 'Enter your name').max(100, 'Name is too long') })

/** Only same-site relative paths are allowed as redirect targets (no open redirect). */
function safeNext(next: string | null): string {
  return next && next.startsWith('/') && !next.startsWith('//') ? next : '/'
}

export function LoginPage() {
  useDocumentTitle('Login')
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const next = safeNext(params.get('next'))
  const { status, signIn, setUser } = useAuth()

  const [step, setStep] = useState<'phone' | 'otp' | 'name'>('phone')
  const [challengeId, setChallengeId] = useState('')
  const [code, setCode] = useState('')
  const [secondsLeft, setSecondsLeft] = useState(0)
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  const phoneForm = useForm({ resolver: zodResolver(phoneSchema), defaultValues: { phone: '' } })
  const nameForm = useForm({ resolver: zodResolver(nameSchema), defaultValues: { fullName: '' } })

  useEffect(() => {
    if (secondsLeft <= 0) return
    const t = setTimeout(() => setSecondsLeft((s) => s - 1), 1000)
    return () => clearTimeout(t)
  }, [secondsLeft])

  // Already signed in (e.g. opened /login directly) → go on.
  if (status === 'authenticated' && step !== 'name') return <Navigate to={next} replace />

  async function run(fn: () => Promise<void>, byCode: Record<string, string> = {}) {
    setBusy(true)
    setError(undefined)
    try {
      await fn()
    } catch (e) {
      setError(errorMessage(e, byCode))
    } finally {
      setBusy(false)
    }
  }

  const sendOtp = (phone: string) =>
    run(async () => {
      const r = await authApi.requestOtp(phone)
      setChallengeId(r.challengeId ?? '')
      setCode('')
      setSecondsLeft(r.resendAfterSeconds ?? 30)
      setStep('otp')
    })

  const verify = () =>
    run(async () => {
      const tokens = await authApi.verifyOtp(challengeId, code)
      if (!tokens.user?.fullName) setStep('name')
      signIn(tokens)
      if (tokens.user?.fullName) navigate(next, { replace: true })
    }, OTP_ERRORS)

  const phone = phoneForm.getValues('phone')

  return (
    <div className="flex min-h-[calc(100dvh-3.5rem)] items-start justify-center bg-gradient-to-b from-primary-50 to-surface-50 px-4 py-10 md:items-center">
      <div className="w-full max-w-md rounded-lg bg-white p-6 shadow-xl ring-1 ring-ink-900/5 md:p-8">
        {step === 'phone' && (
          <form noValidate className="flex flex-col gap-5" onSubmit={phoneForm.handleSubmit(({ phone }) => sendOtp(phone))}>
            <div>
              <h1 className="text-display font-bold text-ink-900">Login or sign up</h1>
              <p className="mt-1 text-meta text-ink-500">We'll send a one-time code to your mobile. No password needed.</p>
            </div>
            <PhoneInput label="Mobile number" autoFocus error={phoneForm.formState.errors.phone?.message} {...phoneForm.register('phone')} />
            {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
            <Button type="submit" size="lg" block loading={busy}>Get OTP</Button>
            <p className="text-caption text-ink-500">By continuing you agree to {APP_NAME}'s terms and privacy policy.</p>
          </form>
        )}

        {step === 'otp' && (
          <form
            noValidate
            className="flex flex-col gap-5"
            onSubmit={(e) => {
              e.preventDefault()
              void verify()
            }}
          >
            <div>
              <h1 className="text-display font-bold text-ink-900">Enter OTP</h1>
              <p className="mt-1 text-meta text-ink-500">
                Sent to <strong className="text-ink-900">+91 {phone}</strong>{' '}
                <button type="button" className="font-semibold text-primary-600 underline" onClick={() => setStep('phone')}>
                  Change
                </button>
              </p>
            </div>
            <OtpInput value={code} onChange={setCode} error={error} />
            {secondsLeft > 0 ? (
              <p className="text-meta text-ink-500">Resend code in 0:{String(secondsLeft).padStart(2, '0')}</p>
            ) : (
              <button type="button" className="self-start text-meta font-semibold text-primary-600 underline" onClick={() => void sendOtp(phone)}>
                Resend code
              </button>
            )}
            <Button type="submit" size="lg" block loading={busy} disabled={code.length !== 6}>Verify &amp; continue</Button>
          </form>
        )}

        {step === 'name' && (
          <form
            noValidate
            className="flex flex-col gap-5"
            onSubmit={nameForm.handleSubmit(({ fullName }) =>
              run(async () => {
                setUser(await authApi.updateMe({ fullName }))
                navigate(next, { replace: true })
              }),
            )}
          >
            <div>
              <h1 className="text-display font-bold text-ink-900">Welcome to {APP_NAME}!</h1>
              <p className="mt-1 text-meta text-ink-500">What should owners and brokers call you?</p>
            </div>
            <Input label="Your name" autoComplete="name" autoFocus error={nameForm.formState.errors.fullName?.message} {...nameForm.register('fullName')} />
            {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
            <Button type="submit" size="lg" block loading={busy}>Continue</Button>
            <button type="button" className="text-meta text-ink-500 underline" onClick={() => navigate(next, { replace: true })}>
              Skip for now
            </button>
          </form>
        )}
      </div>
    </div>
  )
}
