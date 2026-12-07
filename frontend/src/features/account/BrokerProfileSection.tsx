import { zodResolver } from '@hookform/resolvers/zod'
import { useEffect, useRef, useState } from 'react'
import { Controller, useForm, useWatch } from 'react-hook-form'
import { useLocation } from 'react-router'
import { z } from 'zod'
import { hasRole, useAuth } from '@/features/auth'
import { useCities } from '@/features/locations'
import { ApiError } from '@/shared/api/http'
import type { BrokerProfile, BrokerProfileInput, UserProfile } from '@/shared/api/types'
import { errorMessage, fieldErrors } from '@/shared/lib/errors'
import { Badge, Button, Chip, Input, Sheet, Skeleton, Textarea } from '@/shared/ui'
import { useSaveBrokerProfile } from './api'

// Copy: docs/design/screens/broker-profile.md
const VERIFICATION_LABEL = { UNVERIFIED: 'Not verified', PENDING: 'Under review', VERIFIED: 'Verified', REJECTED: 'Not approved' } as const
const UNKNOWN_CITY = "One of these cities isn't available any more. Pick again."
const FIELD_LABELS = { operatingCities: 'Cities', agencyName: 'Agency name', reraNumber: 'RERA number', officeAddress: 'Office address', yearsExperience: 'Years of experience', bio: 'About you' }
const BIO_MAX = 1000
/** The bio counter is announced to screen readers only this close to the limit. */
const BIO_ANNOUNCE_WITHIN = 50
const canApply = (status: string, hasProfile: boolean) => !hasProfile || status === 'UNVERIFIED' || status === 'REJECTED'

// Mirrors the contract's BrokerProfileInput limits (lengths, ≥ 1 city, whole years ≥ 0); the API decides the rest.
const schema = z.object({
  operatingCities: z.array(z.string()).min(1, 'Pick at least one city.'),
  agencyName: z.string().trim().max(150, 'Agency name is too long'),
  reraNumber: z.string().trim().max(50, 'RERA number is too long'),
  officeAddress: z.string().trim().max(300, 'Office address is too long'),
  yearsExperience: z.string().trim().regex(/^\d*$/, 'Enter whole years, like 5'),
  bio: z.string().trim().max(BIO_MAX, `Keep it under ${BIO_MAX} characters`),
})
type FormValues = z.infer<typeof schema>
type FieldName = keyof FormValues

/** The API re-queues these to PENDING on save (ProfileService.saveBrokerProfile), so warn first. */
function needsConfirm(user: UserProfile | null): boolean {
  const status = user?.brokerProfile?.verificationStatus
  return !user?.brokerProfile || !hasRole(user, 'BROKER') || status === 'UNVERIFIED' || status === 'REJECTED'
}

const defaults = (user: UserProfile | null): FormValues => {
  const p = user?.brokerProfile
  return {
    operatingCities: p?.operatingCities ?? [],
    agencyName: p?.agencyName ?? '',
    reraNumber: p?.reraNumber ?? '',
    officeAddress: p?.officeAddress ?? '',
    yearsExperience: p?.yearsExperience != null ? String(p.yearsExperience) : '',
    bio: p?.bio ?? '',
  }
}

const toInput = (v: FormValues): BrokerProfileInput => ({
  operatingCities: v.operatingCities,
  agencyName: v.agencyName || undefined,
  reraNumber: v.reraNumber || undefined,
  officeAddress: v.officeAddress || undefined,
  yearsExperience: v.yearsExperience ? Number(v.yearsExperience) : undefined,
  bio: v.bio || undefined,
})

function savedText(status: BrokerProfile['verificationStatus']) {
  return status === 'PENDING' ? "Broker profile saved. It's under review now." : 'Broker profile saved.'
}

export function BrokerProfileSection() {
  const { user } = useAuth()
  const { hash, key } = useLocation()
  const profile = user?.brokerProfile
  const status = profile?.verificationStatus ?? 'UNVERIFIED'
  const [editing, setEditing] = useState(() => hash === '#broker' && canApply(status, !!profile))
  const [saved, setSaved] = useState<string>()
  const sectionRef = useRef<HTMLElement>(null)
  const headingRef = useRef<HTMLHeadingElement>(null)
  const [openedFor, setOpenedFor] = useState(key)

  // /account#broker (first load or in-app link): open the form when the user can apply.
  if (openedFor !== key) {
    setOpenedFor(key)
    if (hash === '#broker' && canApply(status, !!profile)) setEditing(true)
  }

  // …and bring the section into view with focus on its heading (location.key changes on every navigation).
  useEffect(() => {
    if (hash !== '#broker') return
    sectionRef.current?.scrollIntoView?.({ block: 'start' })
    headingRef.current?.focus({ preventScroll: true })
  }, [hash, key])

  return (
    <section ref={sectionRef} id="broker" aria-labelledby="broker-title" className="flex scroll-mt-20 flex-col gap-3 rounded-lg border border-line-200 bg-white p-5">
      <h2 ref={headingRef} id="broker-title" tabIndex={-1} className="outline-none text-title font-semibold text-ink-900">Broker profile</h2>
      {saved && <p role="status" className="text-meta text-success-600">{saved}</p>}
      {editing ? (
        <BrokerProfileForm
          onCancel={profile ? () => setEditing(false) : undefined}
          onSaved={(result) => {
            setEditing(false)
            setSaved(savedText(result.verificationStatus))
          }}
        />
      ) : (
        <BrokerSummary user={user} onEdit={() => { setSaved(undefined); setEditing(true) }} />
      )}
    </section>
  )
}

function BrokerSummary({ user, onEdit }: { user: UserProfile | null; onEdit: () => void }) {
  const cities = useCities()
  const profile = user?.brokerProfile
  if (!profile) {
    return (
      <>
        <p className="text-meta text-ink-500">Are you a broker? Verified brokers get a free CRM for leads, follow-ups and site visits.</p>
        <Button className="self-start" onClick={onEdit}>Become a broker</Button>
      </>
    )
  }
  const status = profile.verificationStatus ?? 'UNVERIFIED'
  const cityNames = (profile.operatingCities ?? []).map((slug) => cities.data?.find((c) => c.slug === slug)?.name ?? slug)
  return (
    <>
      <p className="flex items-center gap-2 text-meta text-ink-700">
        Verification: <Badge tone={status === 'VERIFIED' ? 'verified' : 'neutral'}>{VERIFICATION_LABEL[status]}</Badge>
      </p>
      {profile.agencyName && <p className="font-semibold text-ink-900">{profile.agencyName}</p>}
      {cityNames.length > 0 && <p className="text-meta text-ink-700">{cityNames.join(' · ')}</p>}
      {profile.reraNumber && <p className="text-meta text-ink-700">RERA {profile.reraNumber}</p>}
      {status === 'PENDING' && (
        <p className="text-meta text-ink-500">
          We'll let you know when an admin has checked your profile. Until then you can't post or renew listings; your live listings stay live.
        </p>
      )}
      {status === 'REJECTED' && <p className="text-meta text-ink-500">Your broker profile was not approved. Update it and save to apply again.</p>}
      {status === 'UNVERIFIED' && <p className="text-meta text-ink-500">Verified brokers get the CRM: a lead pipeline, follow-up reminders and site visit planning.</p>}
      {status === 'REJECTED' || status === 'UNVERIFIED' ? (
        <Button className="self-start" onClick={onEdit}>{status === 'REJECTED' ? 'Update and re-apply' : 'Complete broker profile'}</Button>
      ) : (
        <Button variant="secondary" className="self-start" onClick={onEdit}>Edit broker profile</Button>
      )}
    </>
  )
}

function BrokerProfileForm({ onCancel, onSaved }: { onCancel?: () => void; onSaved: (p: BrokerProfile) => void }) {
  const { user } = useAuth()
  const cities = useCities()
  const save = useSaveBrokerProfile()
  const [confirming, setConfirming] = useState(false)
  const [error, setError] = useState<string>()
  const activeSlugs = (cities.data ?? []).map((c) => c.slug ?? '').filter(Boolean)
  const form = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: defaults(user) })
  const errs = form.formState.errors
  const preferred = !user?.brokerProfile && user?.preferredCity && activeSlugs.includes(user.preferredCity) ? user.preferredCity : undefined

  // New profile: pre-select the preferred city once the active cities are known.
  useEffect(() => {
    if (preferred && form.getValues('operatingCities').length === 0 && !form.formState.isDirty) form.setValue('operatingCities', [preferred])
  }, [preferred, form])
  const bioLength = useWatch({ control: form.control, name: 'bio' }).length

  const submit = async (values: FormValues) => {
    setError(undefined)
    try {
      onSaved(await save.mutateAsync(toInput(values)))
    } catch (e) {
      if (e instanceof ApiError && e.code === 'UNKNOWN_CITY') {
        form.setError('operatingCities', { message: UNKNOWN_CITY })
        return
      }
      const fields = fieldErrors(e, FIELD_LABELS)
      const unmapped: string[] = []
      for (const [field, message] of Object.entries(fields)) {
        const name = field.replace(/\[\d+\]$/, '')
        if (name in FIELD_LABELS) form.setError(name as FieldName, { message })
        else unmapped.push(message)
      }
      // Fields the form doesn't show still need to be seen; with no field errors at all, use the global copy.
      if (unmapped.length) setError(unmapped.join(' '))
      else if (!Object.keys(fields).length) setError(errorMessage(e, {}, FIELD_LABELS))
    }
  }

  const onSubmit = form.handleSubmit((values) => (needsConfirm(user) ? setConfirming(true) : submit(values)))

  return (
    <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4" aria-label="Broker profile form">
      <fieldset className="flex flex-col gap-2" aria-describedby={errs.operatingCities ? 'cities-error' : undefined}>
        <legend className="mb-1 text-meta font-medium text-ink-900">Cities you work in *</legend>
        {cities.isPending ? (
          <div className="flex gap-2" aria-label="Loading cities">
            <Skeleton className="h-11 w-24 rounded-full" />
            <Skeleton className="h-11 w-24 rounded-full" />
          </div>
        ) : cities.isError ? (
          <p className="flex items-center gap-2 text-meta text-danger-600">
            Couldn't load cities.
            <Button variant="ghost" onClick={() => cities.refetch()}>Retry</Button>
          </p>
        ) : activeSlugs.length === 0 ? (
          <p className="text-meta text-ink-500">No cities are open yet.</p>
        ) : (
          <Controller
            control={form.control}
            name="operatingCities"
            render={({ field }) => (
              <div className="flex flex-wrap gap-2">
                {(cities.data ?? []).map((c) => {
                  const selected = field.value.includes(c.slug ?? '')
                  return (
                    <Chip
                      key={c.slug}
                      selected={selected}
                      onClick={() => field.onChange(selected ? field.value.filter((s) => s !== c.slug) : [...field.value, c.slug ?? ''])}
                    >
                      {c.name}
                    </Chip>
                  )
                })}
              </div>
            )}
          />
        )}
        {errs.operatingCities && <p id="cities-error" className="text-meta text-danger-600">{errs.operatingCities.message}</p>}
      </fieldset>
      <Input label="Agency name" autoComplete="organization" maxLength={150} error={errs.agencyName?.message} {...form.register('agencyName')} />
      <Input label="RERA number" maxLength={50} hint="If you have one" error={errs.reraNumber?.message} {...form.register('reraNumber')} />
      <Textarea label="Office address" maxLength={300} autoComplete="street-address" error={errs.officeAddress?.message} {...form.register('officeAddress')} />
      <Input label="Years of experience" inputMode="numeric" error={errs.yearsExperience?.message} {...form.register('yearsExperience')} />
      <Textarea
        label="About you"
        maxLength={BIO_MAX}
        error={errs.bio?.message}
        hint={
          <>
            <span aria-hidden>{bioLength}/{BIO_MAX}</span>
            <span className="sr-only" aria-live="polite">
              {BIO_MAX - bioLength <= BIO_ANNOUNCE_WITHIN ? `${BIO_MAX - bioLength} characters left` : ''}
            </span>
          </>
        }
        {...form.register('bio')}
      />
      {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
      <div className="flex flex-col gap-2 sm:flex-row">
        <Button type="submit" loading={save.isPending} disabled={!cities.isPending && !cities.isError && activeSlugs.length === 0}>
          Save broker profile
        </Button>
        {onCancel && <Button variant="ghost" onClick={onCancel}>Cancel</Button>}
      </div>

      <Sheet
        open={confirming}
        title="Apply as a broker?"
        onClose={() => setConfirming(false)}
        footer={
          <div className="flex flex-col gap-2 sm:flex-row">
            <Button
              loading={save.isPending}
              onClick={async () => {
                await form.handleSubmit(submit)()
                setConfirming(false)
              }}
            >
              Yes, apply
            </Button>
            <Button variant="ghost" onClick={() => setConfirming(false)}>Cancel</Button>
          </div>
        }
      >
        <p className="text-body text-ink-700">
          Your account becomes a broker account pending verification. Until an admin verifies you, you can't post or renew listings (your live listings stay live).
        </p>
      </Sheet>
    </form>
  )
}
