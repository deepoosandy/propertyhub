import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { Controller, useForm, useWatch } from 'react-hook-form'
import { Link, useBlocker, useNavigate, useParams } from 'react-router'
import { z } from 'zod'
import { useAuth } from '@/features/auth'
import { useCities, useLocalities } from '@/features/locations'
import { BEDROOM_OPTIONS, BUDGET_STEPS, PROPERTY_TYPES } from '@/features/search'
import { isPlanLimitError, PlanLimitMessage } from '@/features/subscription'
import { ApiError } from '@/shared/api/http'
import type { LeadDetail, LeadRequirement, PropertyType, TransactionType } from '@/shared/api/types'
import { fieldErrors } from '@/shared/lib/errors'
import { formatPrice, PROPERTY_TYPE_LABEL } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, Chip, Input, PhoneInput, Select, Sheet, Skeleton, Textarea, useToast } from '@/shared/ui'
import { useCreateLead, useLead, useUpdateLead } from '../api'
import { CrmError } from '../components/CrmGate'
import { CRM_ERRORS, CRM_FIELD_LABELS, MANUAL_SOURCES, SOURCE_LABEL } from '../labels'
import { crmErrorText } from '../useMutationErrorText'

// Mirrors contract limits only (LeadInput / LeadUpdate); the API validates the rest.
const schema = z
  .object({
    contactName: z.string().trim().min(1, 'Enter a name').max(100, 'Name is too long'),
    phone: z.string().regex(/^[6-9]\d{9}$/, 'Enter a 10-digit mobile number.'),
    contactEmail: z.union([z.literal(''), z.email('Enter a valid email').max(254)]),
    source: z.enum(MANUAL_SOURCES),
    city: z.string().min(1, 'Choose a city'),
    transactionType: z.enum(['SALE', 'RENT']).optional(),
    propertyTypes: z.array(z.string()).max(10),
    bedrooms: z.array(z.number()).max(10),
    budgetMin: z.string(),
    budgetMax: z.string(),
    localities: z.array(z.string().max(100)).max(20),
    notes: z.string().max(2000, 'Notes can be at most 2000 characters'),
  })
  .refine((v) => !v.budgetMin || !v.budgetMax || Number(v.budgetMin) <= Number(v.budgetMax), {
    path: ['budgetMax'],
    message: 'Maximum must be at least the minimum',
  })
type Form = z.infer<typeof schema>

const toggle = <T,>(list: T[], v: T) => (list.includes(v) ? list.filter((x) => x !== v) : [...list, v])

function defaults(lead: LeadDetail | undefined, city: string): Form {
  const r = lead?.requirement
  return {
    contactName: lead?.contactName ?? '',
    phone: lead?.contactPhone.replace(/^\+91/, '') ?? '',
    contactEmail: lead?.contactEmail ?? '',
    source: lead && lead.source !== 'ENQUIRY' ? lead.source : 'MANUAL',
    city: lead?.city?.slug ?? city,
    transactionType: r?.transactionType,
    propertyTypes: r?.propertyTypes ?? [],
    bedrooms: r?.bedrooms ?? [],
    budgetMin: r?.budgetMin ? String(r.budgetMin) : '',
    budgetMax: r?.budgetMax ? String(r.budgetMax) : '',
    localities: r?.localities ?? [],
    notes: lead?.notes ?? '',
  }
}

function requirementOf(v: Form): LeadRequirement {
  return {
    transactionType: v.transactionType,
    propertyTypes: v.propertyTypes as PropertyType[],
    bedrooms: v.bedrooms,
    budgetMin: v.budgetMin ? Number(v.budgetMin) : undefined,
    budgetMax: v.budgetMax ? Number(v.budgetMax) : undefined,
    localities: v.localities,
  }
}

function LeadForm({ lead }: { lead?: LeadDetail }) {
  const navigate = useNavigate()
  const toast = useToast()
  const { user } = useAuth()
  const cities = useCities()
  // Broker's operating cities (REQ-003 r8) when the profile lists them, else every city.
  const operating = user?.brokerProfile?.operatingCities ?? []
  const cityOptions = (cities.data ?? []).filter((c) => !operating.length || operating.includes(c.slug ?? ''))
  const form = useForm<Form>({
    resolver: zodResolver(schema),
    defaultValues: defaults(lead, operating.length === 1 ? operating[0]! : ''),
  })
  const v = useWatch({ control: form.control })
  const localities = useLocalities(v.city || undefined)
  const [localityText, setLocalityText] = useState('')
  const [duplicate, setDuplicate] = useState<string>()
  const [error, setError] = useState<string>()
  const [limitError, setLimitError] = useState<unknown>()
  const [saved, setSaved] = useState(false)
  const create = useCreateLead()
  const update = useUpdateLead()
  const blocker = useBlocker(({ currentLocation, nextLocation }) => form.formState.isDirty && !saved && currentLocation.pathname !== nextLocation.pathname)

  const onSubmit = form.handleSubmit(async (f) => {
    setError(undefined)
    setLimitError(undefined)
    setDuplicate(undefined)
    const base = {
      contactName: f.contactName.trim(),
      contactPhone: `+91${f.phone}`,
      city: f.city,
      requirement: requirementOf(f),
    }
    try {
      let id: string
      if (lead) {
        const phoneChanged = base.contactPhone !== lead.contactPhone
        const res = await update.mutateAsync({
          id: lead.id,
          version: lead.version,
          ...base,
          contactPhone: phoneChanged ? base.contactPhone : undefined,
          contactEmail: f.contactEmail,
          notes: f.notes,
        })
        id = res.id
      } else {
        const res = await create.mutateAsync({
          ...base,
          source: f.source,
          contactEmail: f.contactEmail || undefined,
          notes: f.notes.trim() || undefined,
        })
        id = res.id
      }
      setSaved(true)
      toast.show(lead ? 'Lead updated.' : 'Lead added.')
      // Let the blocker see `saved` before leaving.
      setTimeout(() => navigate(`/crm/leads/${id}`, { replace: true }), 0)
    } catch (e) {
      if (isPlanLimitError(e)) {
        setLimitError(e)
        return
      }
      if (e instanceof ApiError && e.code === 'LEAD_DUPLICATE') {
        setDuplicate(e.member('leadId') ?? '')
        form.setError('phone', { message: CRM_ERRORS.LEAD_DUPLICATE })
        return
      }
      const fields = fieldErrors(e, CRM_FIELD_LABELS)
      if (fields.contactName) form.setError('contactName', { message: fields.contactName })
      if (fields.contactPhone) form.setError('phone', { message: fields.contactPhone })
      if (e instanceof ApiError && e.code === 'INVALID_PHONE') form.setError('phone', { message: CRM_ERRORS.INVALID_PHONE })
      else if (e instanceof ApiError && (e.code === 'CITY_NOT_SERVED' || e.code === 'CITY_NOT_FOUND')) form.setError('city', { message: CRM_ERRORS[e.code] })
      else setError(crmErrorText(e))
    }
  })

  const errs = form.formState.errors
  const tx: TransactionType = v.transactionType ?? 'SALE'
  const steps = BUDGET_STEPS[tx]
  const localityNames = (localities.data ?? []).map((l) => l.name ?? '').filter(Boolean)
  const addLocality = () => {
    const name = localityText.trim()
    if (!name) return
    const cur = form.getValues('localities')
    if (!cur.includes(name) && cur.length < 20) form.setValue('localities', [...cur, name], { shouldDirty: true })
    setLocalityText('')
  }

  return (
    <form noValidate onSubmit={onSubmit} className="mx-auto flex w-full max-w-2xl flex-col gap-4 px-4 py-6 md:rounded-lg md:border md:border-line-200 md:bg-white md:p-6">
      <div className="flex items-center justify-between">
        <h1 className="text-display font-bold text-ink-900">{lead ? 'Edit lead' : 'Add lead'}</h1>
        <Link to={lead ? `/crm/leads/${lead.id}` : '/crm/leads'} className="flex h-11 items-center text-meta font-semibold text-primary-600">Cancel</Link>
      </div>
      <Input label="Name" autoComplete="off" maxLength={100} error={errs.contactName?.message} {...form.register('contactName')} />
      <div className="flex flex-col gap-1">
        <PhoneInput label="Mobile number" autoComplete="off" error={errs.phone?.message} {...form.register('phone')} />
        {duplicate && (
          <Link to={`/crm/leads/${duplicate}`} className="flex h-11 items-center self-start text-meta font-semibold text-primary-600">
            Open existing lead ›
          </Link>
        )}
      </div>
      <Input label="Email (optional)" type="email" autoComplete="off" error={errs.contactEmail?.message} {...form.register('contactEmail')} />
      {lead ? (
        <p className="text-meta text-ink-500">Source: {SOURCE_LABEL[lead.source]}</p>
      ) : (
        <fieldset className="flex flex-col gap-1">
          <legend className="mb-1 text-meta font-medium text-ink-900">Source</legend>
          <div className="flex flex-wrap gap-2">
            {MANUAL_SOURCES.map((s) => (
              <Chip key={s} selected={v.source === s} onClick={() => form.setValue('source', s, { shouldDirty: true })}>{SOURCE_LABEL[s]}</Chip>
            ))}
          </div>
        </fieldset>
      )}
      <Select label="City" error={errs.city?.message} {...form.register('city')}>
        <option value="">Choose a city</option>
        {cityOptions.map((c) => (
          <option key={c.slug} value={c.slug}>{c.name}</option>
        ))}
      </Select>

      <h2 className="mt-2 border-t border-line-200 pt-4 text-title font-semibold text-ink-900">Requirement (optional)</h2>
      <div className="grid gap-4 md:grid-cols-2">
        <fieldset className="flex flex-col gap-1">
          <legend className="mb-1 text-meta font-medium text-ink-900">Looking to</legend>
          <div className="flex gap-2">
            {(['SALE', 'RENT'] as const).map((t) => (
              <Chip
                key={t}
                selected={v.transactionType === t}
                onClick={() => {
                  form.setValue('transactionType', v.transactionType === t ? undefined : t, { shouldDirty: true })
                  form.setValue('budgetMin', '')
                  form.setValue('budgetMax', '')
                }}
              >
                {t === 'SALE' ? 'Buy' : 'Rent'}
              </Chip>
            ))}
          </div>
        </fieldset>
        <fieldset className="flex flex-col gap-1">
          <legend className="mb-1 text-meta font-medium text-ink-900">BHK</legend>
          <Controller
            control={form.control}
            name="bedrooms"
            render={({ field }) => (
              <div className="flex flex-wrap gap-2">
                {BEDROOM_OPTIONS.map((n) => (
                  <Chip key={n} selected={field.value.includes(n)} onClick={() => field.onChange(toggle(field.value, n))}>{n}</Chip>
                ))}
              </div>
            )}
          />
        </fieldset>
      </div>
      <fieldset className="flex flex-col gap-1">
        <legend className="mb-1 text-meta font-medium text-ink-900">Property type</legend>
        <Controller
          control={form.control}
          name="propertyTypes"
          render={({ field }) => (
            <div className="flex flex-wrap gap-2">
              {PROPERTY_TYPES.map((t) => (
                <Chip key={t} selected={field.value.includes(t)} onClick={() => field.onChange(toggle(field.value, t))}>{PROPERTY_TYPE_LABEL[t]}</Chip>
              ))}
            </div>
          )}
        />
      </fieldset>
      <div className="grid grid-cols-2 gap-2">
        <Select label="Budget from" {...form.register('budgetMin')}>
          <option value="">Any</option>
          {steps.map((s) => <option key={s} value={s}>{formatPrice(s, tx)}</option>)}
        </Select>
        <Select label="Budget up to" error={errs.budgetMax?.message} {...form.register('budgetMax')}>
          <option value="">Any</option>
          {steps.map((s) => <option key={s} value={s}>{formatPrice(s, tx)}</option>)}
        </Select>
      </div>
      <div className="flex flex-col gap-2">
        <div className="flex items-end gap-2">
          <div className="flex-1">
            <Input
              label="Localities"
              list="lead-localities"
              placeholder={v.city ? 'Search locality…' : 'Choose a city first'}
              disabled={!v.city}
              value={localityText}
              maxLength={100}
              onChange={(e) => setLocalityText(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault()
                  addLocality()
                }
              }}
            />
            <datalist id="lead-localities">
              {localityNames.map((n) => <option key={n} value={n} />)}
            </datalist>
          </div>
          <Button variant="secondary" disabled={!localityText.trim()} onClick={addLocality}>Add</Button>
        </div>
        {!!v.localities?.length && (
          <div className="flex flex-wrap gap-2">
            {v.localities.map((n) => (
              <Chip key={n} onRemove={() => form.setValue('localities', form.getValues('localities').filter((x) => x !== n), { shouldDirty: true })}>{n}</Chip>
            ))}
          </div>
        )}
      </div>
      <Textarea label="Notes (optional)" maxLength={2000} error={errs.notes?.message} hint={`${v.notes?.length ?? 0}/2000`} {...form.register('notes')} />
      {error && <p role="alert" className="text-meta text-danger-600">{error}</p>}
      {limitError !== undefined && <p role="alert" className="text-meta text-danger-600"><PlanLimitMessage error={limitError} /></p>}
      <div className="sticky bottom-20 lg:bottom-4">
        <Button type="submit" size="lg" block loading={create.isPending || update.isPending}>Save lead</Button>
      </div>

      <Sheet open={blocker.state === 'blocked'} onClose={() => blocker.reset?.()} title="Discard changes?">
        <p className="mb-4 text-body text-ink-700">Your changes to this lead aren't saved yet.</p>
        <div className="grid grid-cols-2 gap-2">
          <Button variant="secondary" onClick={() => blocker.reset?.()}>Keep editing</Button>
          <Button variant="danger" onClick={() => blocker.proceed?.()}>Discard</Button>
        </div>
      </Sheet>
    </form>
  )
}

export function LeadFormPage() {
  const { id } = useParams()
  useDocumentTitle(id ? 'Edit lead · CRM' : 'Add lead · CRM')
  const q = useLead(id)
  if (!id) return <LeadForm />
  if (q.isPending) return <div className="flex flex-col gap-3 px-4 py-6" aria-busy><Skeleton className="h-8 w-40" /><Skeleton className="h-64 w-full" /></div>
  if (q.isError) return <CrmError error={q.error} onRetry={() => void q.refetch()} />
  return <LeadForm key={q.data.id} lead={q.data} />
}
