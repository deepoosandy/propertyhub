import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { z } from 'zod'
import { formatRupees } from '@/features/subscription'
import { ApiError } from '@/shared/api/http'
import type { AdminPlan, PlanUpdate } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Badge, Button, cx, EmptyState, ErrorState, Input, Skeleton, Switch, useToast } from '@/shared/ui'
import { AdminNav } from '../AdminNav'
import { useAdminPlans, useUpdatePlan } from './api'

const PLAN_ERRORS: Record<string, string> = {
  VERSION_CONFLICT: "Someone else changed this plan. We've loaded the latest version; check it and save again.",
  PLAN_NOT_FOUND: 'This plan no longer exists.',
}
const FIELD_LABELS: Record<string, string> = {
  pricePaise: 'Price',
  quarterlyDiscountPct: 'Quarterly discount',
  yearlyDiscountPct: 'Yearly discount',
  maxActiveListings: 'Active listings',
  maxOperatingCities: 'Operating cities',
  maxOpenLeads: 'Open leads',
  featuredPerMonth: 'Featured listings a month',
}

/** Sanity cap against typos (an extra zero or two); not a business rule. */
const MAX_PRICE_RUPEES = 10_00_000

const intText = (msg: string, max?: number) =>
  z.string().trim().regex(/^\d+$/, msg).refine((v) => max === undefined || Number(v) <= max, msg)

const limit = z.object({ value: z.string(), unlimited: z.boolean() })

const schema = z
  .object({
    name: z.string().trim().min(1, 'Enter a name').max(60, 'Name is too long'),
    price: z
      .string()
      .trim()
      .regex(/^\d+(\.\d{1,2})?$/, 'Enter a price in rupees, e.g. 999')
      .refine((v) => Number(v) <= MAX_PRICE_RUPEES, 'Price can be at most ₹10,00,000'),
    quarterlyDiscountPct: intText('Enter 0 to 90', 90),
    yearlyDiscountPct: intText('Enter 0 to 90', 90),
    maxActiveListings: limit,
    maxOperatingCities: limit,
    maxOpenLeads: limit,
    featuredPerMonth: intText('Enter a whole number'),
    crmEnabled: z.boolean(),
    smsReminders: z.boolean(),
    dailySummarySms: z.boolean(),
    priorityReview: z.boolean(),
    isActive: z.boolean(),
  })
  .superRefine((f, ctx) => {
    for (const k of ['maxActiveListings', 'maxOperatingCities', 'maxOpenLeads'] as const) {
      if (!f[k].unlimited && !/^\d+$/.test(f[k].value.trim()))
        ctx.addIssue({ code: 'custom', path: [k, 'value'], message: 'Enter a whole number or tick Unlimited' })
    }
  })
type PlanForm = z.infer<typeof schema>
type LimitKey = 'maxActiveListings' | 'maxOperatingCities' | 'maxOpenLeads'
type FlagKey = 'crmEnabled' | 'smsReminders' | 'dailySummarySms' | 'priorityReview' | 'isActive'

const toForm = (p: AdminPlan): PlanForm => {
  const lim = (n: number | undefined) => ({ value: n === undefined ? '' : String(n), unlimited: n === undefined })
  return {
    name: p.name,
    price: String(p.pricePaise / 100),
    quarterlyDiscountPct: String(p.quarterlyDiscountPct),
    yearlyDiscountPct: String(p.yearlyDiscountPct),
    maxActiveListings: lim(p.maxActiveListings),
    maxOperatingCities: lim(p.maxOperatingCities),
    maxOpenLeads: lim(p.maxOpenLeads),
    featuredPerMonth: String(p.featuredPerMonth),
    crmEnabled: p.crmEnabled,
    smsReminders: p.smsReminders,
    dailySummarySms: p.dailySummarySms,
    priorityReview: p.priorityReview,
    isActive: p.isActive,
  }
}

/** Form → PlanUpdate: ₹ → paise; an "Unlimited" limit is left out (absent = unlimited in the contract). */
function toPlanUpdate(f: PlanForm, version: number): PlanUpdate {
  const lim = (l: PlanForm[LimitKey]) => (l.unlimited ? undefined : Number(l.value))
  const body: PlanUpdate = {
    name: f.name.trim(),
    pricePaise: Math.round(Number(f.price) * 100),
    quarterlyDiscountPct: Number(f.quarterlyDiscountPct),
    yearlyDiscountPct: Number(f.yearlyDiscountPct),
    featuredPerMonth: Number(f.featuredPerMonth),
    crmEnabled: f.crmEnabled,
    smsReminders: f.smsReminders,
    dailySummarySms: f.dailySummarySms,
    priorityReview: f.priorityReview,
    isActive: f.isActive,
    version,
  }
  for (const k of ['maxActiveListings', 'maxOperatingCities', 'maxOpenLeads'] as const) {
    const n = lim(f[k])
    if (n !== undefined) body[k] = n
  }
  return body
}

const LIMITS: { key: LimitKey; label: string }[] = [
  { key: 'maxActiveListings', label: 'Active listings' },
  { key: 'maxOperatingCities', label: 'Operating cities' },
  { key: 'maxOpenLeads', label: 'Open leads' },
]
const FLAGS: { key: FlagKey; label: string }[] = [
  { key: 'crmEnabled', label: 'CRM' },
  { key: 'smsReminders', label: 'SMS reminders' },
  { key: 'dailySummarySms', label: 'Daily summary SMS' },
  { key: 'priorityReview', label: 'Priority review' },
  { key: 'isActive', label: 'Active (shown on the pricing page)' },
]

function PlanEditor({ plan, onConflict, onSaved }: { plan: AdminPlan; onConflict: (msg: string) => void; onSaved: () => void }) {
  const toast = useToast()
  const update = useUpdatePlan()
  const [error, setError] = useState<string>()
  const form = useForm<PlanForm>({ resolver: zodResolver(schema), defaultValues: toForm(plan) })
  const v = useWatch({ control: form.control })
  const errs = form.formState.errors

  const onSubmit = form.handleSubmit(async (f) => {
    setError(undefined)
    try {
      await update.mutateAsync({ code: plan.code, body: toPlanUpdate(f, plan.version) })
      toast.show('Plan saved.')
      onSaved()
    } catch (e) {
      if (e instanceof ApiError && e.code === 'VERSION_CONFLICT') onConflict(PLAN_ERRORS.VERSION_CONFLICT!)
      else setError(errorMessage(e, PLAN_ERRORS, FIELD_LABELS))
    }
  })

  return (
    <form noValidate onSubmit={onSubmit} aria-labelledby="plan-edit-title" className="flex flex-col gap-4 rounded-lg border border-line-200 bg-white p-5">
      <div>
        <h2 id="plan-edit-title" className="text-title font-semibold text-ink-900">Edit {plan.name}</h2>
        <p className="text-meta text-ink-500">
          {plan.code} · {plan.audience === 'OWNER' ? 'Owners' : 'Brokers'} · {plan.kind === 'ADD_ON' ? 'Add-on' : 'Plan'} · {plan.durationDays} days
        </p>
      </div>
      <Input label="Name" maxLength={60} error={errs.name?.message} {...form.register('name')} />
      <Input
        label={plan.kind === 'ADD_ON' ? 'Price per purchase (₹, excl. GST)' : 'Price per month (₹, excl. GST)'}
        inputMode="decimal"
        error={errs.price?.message}
        {...form.register('price')}
      />
      <div className="grid grid-cols-2 gap-3">
        <Input label="Quarterly discount %" inputMode="numeric" error={errs.quarterlyDiscountPct?.message} {...form.register('quarterlyDiscountPct')} />
        <Input label="Yearly discount %" inputMode="numeric" error={errs.yearlyDiscountPct?.message} {...form.register('yearlyDiscountPct')} />
      </div>
      {LIMITS.map(({ key, label }) => (
        <div key={key} className="grid grid-cols-[1fr_auto] items-end gap-3">
          <Input label={label} inputMode="numeric" disabled={v[key]?.unlimited} error={errs[key]?.value?.message} {...form.register(`${key}.value`)} />
          <label className="flex h-11 items-center gap-2 text-meta text-ink-900">
            <input type="checkbox" className="size-5 accent-primary-600" aria-label={`${label} unlimited`} {...form.register(`${key}.unlimited`)} />
            Unlimited
          </label>
        </div>
      ))}
      <Input label="Featured listings a month" inputMode="numeric" error={errs.featuredPerMonth?.message} {...form.register('featuredPerMonth')} />
      <ul className="flex flex-col divide-y divide-line-200 rounded-md border border-line-200">
        {FLAGS.map(({ key, label }) => (
          <li key={key} className="flex items-center justify-between gap-3 px-4 py-2 text-meta text-ink-900">
            <span>{label}</span>
            <Switch checked={!!v[key]} label={label} onChange={(on) => form.setValue(key, on, { shouldDirty: true })} />
          </li>
        ))}
      </ul>
      {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
      <Button type="submit" className="self-start" loading={update.isPending}>Save plan</Button>
    </form>
  )
}

function priceLabel(p: AdminPlan) {
  if (p.pricePaise === 0) return 'Free'
  return `${formatRupees(p.pricePaise)}${p.kind === 'PLAN' && p.audience === 'BROKER' ? '/mo' : ''}`
}

export function AdminPlansPage() {
  useDocumentTitle('Plans')
  const plans = useAdminPlans()
  const [selected, setSelected] = useState<string>()
  const [notice, setNotice] = useState<string>()
  const plan = plans.data?.find((p) => p.code === selected)

  const groups = [
    { audience: 'OWNER', title: 'Owners' },
    { audience: 'BROKER', title: 'Brokers' },
  ] as const

  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-6 px-4 py-6">
      <AdminNav />
      <div>
        <h1 className="text-display font-bold text-ink-900">Plans</h1>
        <p className="text-meta text-ink-500">Changes apply at once to everyone on the plan. Prices exclude GST.</p>
      </div>
      {notice && <p role="alert" className="rounded-md bg-accent-50 p-3 text-meta text-ink-900">{notice}</p>}
      {plans.isPending ? (
        <div className="flex flex-col gap-2" aria-busy>
          <Skeleton className="h-16 w-full" />
          <Skeleton className="h-16 w-full" />
        </div>
      ) : plans.isError ? (
        <ErrorState message={errorMessage(plans.error)} onRetry={() => void plans.refetch()} />
      ) : plans.data.length === 0 ? (
        <EmptyState title="No plans yet" />
      ) : (
        <div className="grid gap-6 md:grid-cols-2 md:items-start">
          <div className="flex flex-col gap-4">
            {groups.map((g) => (
              <section key={g.audience} aria-labelledby={`plans-${g.audience}`} className="flex flex-col gap-2">
                <h2 id={`plans-${g.audience}`} className="text-title font-semibold text-ink-900">{g.title}</h2>
                <ul className="flex flex-col gap-2">
                  {plans.data
                    .filter((p) => p.audience === g.audience)
                    .map((p) => (
                      <li key={p.code}>
                        <button
                          type="button"
                          aria-pressed={p.code === selected}
                          aria-label={`Edit ${p.name}`}
                          onClick={() => {
                            setSelected(p.code)
                            setNotice(undefined)
                          }}
                          className={cx(
                            'flex min-h-11 w-full items-center justify-between gap-3 rounded-md border bg-white px-4 py-3 text-left',
                            p.code === selected ? 'border-primary-600' : 'border-line-200 hover:border-primary-500',
                          )}
                        >
                          <span>
                            <span className="flex items-center gap-2 font-semibold text-ink-900">
                              {p.name}
                              {!p.isActive && <Badge>Inactive</Badge>}
                            </span>
                            <span className="text-meta text-ink-500">{p.code}{p.kind === 'ADD_ON' ? ' · add-on' : ''}</span>
                          </span>
                          <span className="text-meta font-semibold text-ink-900">{priceLabel(p)}</span>
                        </button>
                      </li>
                    ))}
                </ul>
              </section>
            ))}
          </div>
          {plan ? (
            <PlanEditor
              key={`${plan.code}-${plan.version}`}
              plan={plan}
              onSaved={() => setNotice(undefined)}
              onConflict={(msg) => {
                setNotice(msg)
                void plans.refetch()
              }}
            />
          ) : (
            <EmptyState title="Select a plan" hint="Its price, limits and features will appear here." />
          )}
        </div>
      )}
    </div>
  )
}
