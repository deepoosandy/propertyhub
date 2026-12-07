import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useNavigate } from 'react-router'
import { z } from 'zod'
import { authApi, hasRole, useAuth } from '@/features/auth'
import { MyPlanCard } from '@/features/subscription'
import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { ArrowRightIcon, Button, Input, PlusIcon } from '@/shared/ui'
import { BrokerProfileSection } from './BrokerProfileSection'

function NavCard({ to, title, hint }: { to: string; title: string; hint: string }) {
  return (
    <Link to={to} className="group flex items-center justify-between rounded-lg border border-line-200 bg-white p-4 transition hover:border-primary-500 hover:shadow-md">
      <span>
        <span className="block font-semibold text-ink-900">{title}</span>
        <span className="text-meta text-ink-500">{hint}</span>
      </span>
      <ArrowRightIcon className="size-5 text-ink-500 transition group-hover:translate-x-0.5 group-hover:text-primary-600" />
    </Link>
  )
}

const schema = z.object({
  fullName: z.string().trim().min(2, 'Enter your name').max(100, 'Name is too long'),
  email: z.union([z.literal(''), z.email('Enter a valid email')]),
})

export function AccountPage() {
  useDocumentTitle('My account')
  const { user, setUser, signOut } = useAuth()
  const navigate = useNavigate()
  const [saved, setSaved] = useState(false)
  const [error, setError] = useState<string>()
  const form = useForm({
    resolver: zodResolver(schema),
    defaultValues: { fullName: user?.fullName ?? '', email: user?.email ?? '' },
  })

  const onSave = form.handleSubmit(async ({ fullName, email }) => {
    setSaved(false)
    setError(undefined)
    try {
      setUser(await authApi.updateMe({ fullName, email: email || undefined }))
      setSaved(true)
    } catch (e) {
      setError(errorMessage(e))
    }
  })

  const initials = (user?.fullName ?? user?.phone ?? '?').trim().slice(0, 1).toUpperCase()

  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-6 px-4 py-8">
      <section className="flex items-center gap-4">
        <span className="flex size-16 items-center justify-center rounded-full bg-gradient-to-br from-primary-600 to-primary-500 text-display font-bold text-white">
          {initials}
        </span>
        <div>
          <h1 className="text-display font-bold text-ink-900">{user?.fullName || 'Your account'}</h1>
          <p className="text-meta text-ink-500">{user?.phone}</p>
        </div>
      </section>

      <div className="grid gap-3 sm:grid-cols-2">
        <Link to="/account/listings" className="group flex items-center justify-between rounded-lg border border-line-200 bg-white p-4 transition hover:border-primary-500 hover:shadow-md">
          <span>
            <span className="block font-semibold text-ink-900">My listings</span>
            <span className="text-meta text-ink-500">Drafts, under review and live</span>
          </span>
          <ArrowRightIcon className="size-5 text-ink-500 transition group-hover:translate-x-0.5 group-hover:text-primary-600" />
        </Link>
        <Link to="/post-property" className="group flex items-center justify-between rounded-lg border border-line-200 bg-white p-4 transition hover:border-primary-500 hover:shadow-md">
          <span>
            <span className="block font-semibold text-ink-900">Post a property</span>
            <span className="text-meta text-ink-500">Free, takes about 5 minutes</span>
          </span>
          <PlusIcon className="size-5 text-primary-600" />
        </Link>
        <NavCard to="/me/enquiries/received" title="Enquiries received" hint="Buyers who contacted you about your listings" />
        <NavCard to="/me/enquiries/sent" title="Enquiries sent" hint="Properties you asked about" />
        <NavCard to="/notifications" title="Notifications" hint="Enquiries, reminders and updates" />
        {hasRole(user, 'BROKER') && <NavCard to="/crm" title="Broker CRM" hint="Leads, follow-ups and site visits" />}
      </div>

      <MyPlanCard />

      <BrokerProfileSection />

      <form noValidate onSubmit={onSave} className="flex flex-col gap-4 rounded-lg border border-line-200 bg-white p-5">
        <h2 className="text-title font-semibold text-ink-900">Profile</h2>
        <Input label="Name" autoComplete="name" error={form.formState.errors.fullName?.message} {...form.register('fullName')} />
        <Input label="Email (optional)" type="email" autoComplete="email" error={form.formState.errors.email?.message} {...form.register('email')} />
        <Input label="Mobile number" value={user?.phone ?? ''} disabled hint="Your login number can't be changed here." />
        {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
        {saved && <p role="status" className="text-meta text-success-600">Profile saved.</p>}
        <Button type="submit" className="self-start" loading={form.formState.isSubmitting}>Save changes</Button>
      </form>

      <Button
        variant="secondary"
        className="self-start"
        onClick={async () => {
          // Leave the protected page first, otherwise the guard bounces to /login.
          navigate('/', { replace: true })
          await signOut()
        }}
      >
        Log out
      </Button>
    </div>
  )
}
