import { zodResolver } from '@hookform/resolvers/zod'
import { useEffect, useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { useAuth } from '@/features/auth'
import { ApiError } from '@/shared/api/http'
import { errorMessage } from '@/shared/lib/errors'
import { ENQUIRY_ERRORS, enquiryError } from '../errors'
import { Button, Input, OtpInput, PhoneInput, Sheet, Textarea } from '@/shared/ui'
import { useCreateEnquiry, useRequestEnquiryOtp } from '../api'
import { enquiryFormSchema, type EnquiryForm } from '../schema'

const DEFAULT_MESSAGE = "I'm interested in this property. Please share details."

interface Props {
  open: boolean
  onClose: () => void
  publicId: string
  posterName?: string
}

type Step = { kind: 'form' } | { kind: 'otp'; challengeId: string } | { kind: 'done' }

export function EnquirySheet({ open, onClose, publicId, posterName }: Props) {
  const [step, setStep] = useState<Step>({ kind: 'form' })
  const [code, setCode] = useState('')
  const [secondsLeft, setSecondsLeft] = useState(0)
  const requestOtp = useRequestEnquiryOtp()
  const createEnquiry = useCreateEnquiry(publicId)

  const { status, user } = useAuth()
  const signedIn = status === 'authenticated'
  const form = useForm<EnquiryForm>({
    resolver: zodResolver(enquiryFormSchema),
    values: {
      name: user?.fullName ?? '',
      phone: user?.phone?.replace(/^\+91/, '') ?? '',
      message: DEFAULT_MESSAGE,
    },
    resetOptions: { keepDirtyValues: true },
  })
  const message = useWatch({ control: form.control, name: 'message' }) ?? ''

  useEffect(() => {
    if (secondsLeft <= 0) return
    const t = setTimeout(() => setSecondsLeft((s) => s - 1), 1000)
    return () => clearTimeout(t)
  }, [secondsLeft])

  function close() {
    onClose()
    if (step.kind === 'done') {
      setStep({ kind: 'form' })
      setCode('')
      form.reset()
    }
  }

  async function sendOtp(phone: string) {
    const result = await requestOtp.mutateAsync(phone)
    setCode('')
    setSecondsLeft(result.resendAfterSeconds ?? 30)
    setStep({ kind: 'otp', challengeId: result.challengeId ?? '' })
  }

  const onSubmitForm = form.handleSubmit(async ({ name, phone, message }) => {
    try {
      if (signedIn) {
        // Contract: logged-in users enquire without an OTP.
        try {
          await createEnquiry.mutateAsync({ name, message, channel: 'FORM' })
          setStep({ kind: 'done' })
        } catch (e) {
          // Session gone (signed out elsewhere): fall back to the OTP flow for this phone.
          if (e instanceof ApiError && e.code === 'OTP_REQUIRED') {
            createEnquiry.reset()
            await sendOtp(phone)
          } else throw e
        }
      } else {
        await sendOtp(phone)
      }
    } catch {
      /* shown via requestOtp.error / createEnquiry.error */
    }
  })

  async function onVerify() {
    if (step.kind !== 'otp') return
    const { name, phone, message } = form.getValues()
    try {
      await createEnquiry.mutateAsync({
        name,
        phone: `+91${phone}`,
        message,
        otpChallengeId: step.challengeId,
        otpCode: code,
        channel: 'FORM',
      })
      setStep({ kind: 'done' })
    } catch {
      /* shown via createEnquiry.error */
    }
  }

  const phone = form.getValues('phone')

  return (
    <Sheet open={open} onClose={close} title={step.kind === 'done' ? 'Enquiry sent' : 'Enquire about this property'}>
      {step.kind === 'form' && (
        <form noValidate onSubmit={onSubmitForm} className="flex flex-col gap-4">
          <Input label="Name" autoComplete="name" error={form.formState.errors.name?.message} {...form.register('name')} />
          <PhoneInput
            label="Mobile number"
            readOnly={signedIn}
            error={form.formState.errors.phone?.message}
            hint={signedIn ? 'From your account.' : "We'll send a one-time code to verify it."}
            {...form.register('phone')}
          />
          <Textarea
            label="Message"
            maxLength={1000}
            error={form.formState.errors.message?.message}
            hint={`${message.length}/1000`}
            {...form.register('message')}
          />
          {(requestOtp.error ?? createEnquiry.error) && (
            <p role="alert" className="text-meta text-danger-600">
              {requestOtp.error ? errorMessage(requestOtp.error, ENQUIRY_ERRORS) : enquiryError(createEnquiry.error)}
            </p>
          )}
          <Button type="submit" size="lg" block loading={requestOtp.isPending || createEnquiry.isPending}>
            Send enquiry
          </Button>
        </form>
      )}

      {step.kind === 'otp' && (
        <div className="flex flex-col gap-4">
          <p className="text-body">
            Enter the code sent to <strong className="text-ink-900">+91 {phone}</strong>{' '}
            <button type="button" className="text-primary-600 underline" onClick={() => { createEnquiry.reset(); setStep({ kind: 'form' }) }}>
              Change
            </button>
          </p>
          <OtpInput
            value={code}
            onChange={setCode}
            error={createEnquiry.error ? enquiryError(createEnquiry.error) : undefined}
          />
          {secondsLeft > 0 ? (
            <p className="text-meta text-ink-500">Resend code in 0:{String(secondsLeft).padStart(2, '0')}</p>
          ) : (
            <button
              type="button"
              className="self-start text-meta text-primary-600 underline"
              onClick={() => void sendOtp(phone).catch(() => undefined)}
            >
              Resend code
            </button>
          )}
          <Button size="lg" block disabled={code.length !== 6} loading={createEnquiry.isPending} onClick={onVerify}>
            Verify &amp; send
          </Button>
        </div>
      )}

      {step.kind === 'done' && (
        <div role="status" className="flex flex-col gap-2 py-4 text-center">
          <p className="text-title font-semibold text-success-600">✔ Enquiry sent</p>
          <p className="text-body">{posterName || 'The poster'} will contact you soon.</p>
        </div>
      )}
    </Sheet>
  )
}
