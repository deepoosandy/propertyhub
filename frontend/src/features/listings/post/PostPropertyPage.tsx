import { zodResolver } from '@hookform/resolvers/zod'
import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { FormProvider, useForm, useWatch } from 'react-hook-form'
import { Link, useNavigate, useParams } from 'react-router'
import { useCities, useLocalities } from '@/features/locations'
import { isPlanLimitError, PlanLimitMessage, subscriptionKeys } from '@/features/subscription'
import type { PropertyDetail, PropertyType } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatArea, formatHeadline, formatPrice, PROPERTY_TYPE_LABEL } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Button, cx, EmptyState, ErrorState, Skeleton } from '@/shared/ui'
import { useProperty } from '../api'
import { RejectionNotice } from '../mine/RejectionNotice'
import { LISTING_ERRORS, listingApi } from './api'
import { BasicsStep, DescribeStep, DetailsStep, PriceStep } from './FormSteps'
import { PhotosStep, type Photo } from './PhotosStep'
import { EMPTY_FORM, fromDetail, postSchema, STEPS, toInput, type PostForm } from './schema'

const DRAFT_KEY = 'ph.postProperty.form'
const PHOTOS_STEP = STEPS.findIndex((s) => s.key === 'photos')
const REVIEW_STEP = STEPS.findIndex((s) => s.key === 'review')

function loadLocal(): PostForm {
  try {
    const raw = sessionStorage.getItem(DRAFT_KEY)
    return raw ? { ...EMPTY_FORM, ...(JSON.parse(raw) as Partial<PostForm>) } : EMPTY_FORM
  } catch {
    return EMPTY_FORM
  }
}

const saveError = (e: unknown): string => errorMessage(e, LISTING_ERRORS)

export function PostPropertyPage() {
  const { id } = useParams()
  const existing = useProperty(id)
  if (id && existing.isPending) {
    return (
      <div className="mx-auto flex max-w-3xl flex-col gap-4 px-4 py-8" aria-busy>
        <Skeleton className="h-8 w-64" />
        <Skeleton className="h-64 w-full" />
      </div>
    )
  }
  if (id && existing.isError) return <ErrorState message={errorMessage(existing.error)} onRetry={() => void existing.refetch()} />
  return <Wizard key={id ?? 'new'} existing={existing.data} />
}

function Wizard({ existing }: { existing?: PropertyDetail }) {
  const navigate = useNavigate()
  const qc = useQueryClient()
  const editing = !!existing
  useDocumentTitle(editing ? 'Edit listing' : 'Post property')

  const form = useForm<PostForm>({
    resolver: zodResolver(postSchema),
    defaultValues: existing ? fromDetail(existing) : loadLocal(),
    mode: 'onTouched',
  })
  const [step, setStep] = useState(0)
  const [draft, setDraft] = useState<{ id: string; version?: number } | null>(
    existing?.id ? { id: existing.id, version: existing.version } : null,
  )
  const [photos, setPhotos] = useState<Photo[]>(
    (existing?.images ?? []).map((m) => ({ media: m, isCover: !!m.isCover })),
  )
  const [photosDirty, setPhotosDirty] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>()
  const [submitted, setSubmitted] = useState(false)
  // Contract: only DRAFT / REJECTED listings can be submitted for review.
  const canSubmit = !existing || existing.status === 'DRAFT' || existing.status === 'REJECTED'

  const values = useWatch({ control: form.control }) as PostForm
  // Keep unsaved progress across reloads (this tab only). Cleared once submitted.
  useEffect(() => {
    if (!editing && !submitted) sessionStorage.setItem(DRAFT_KEY, JSON.stringify(values))
  }, [values, editing, submitted])
  const cities = useCities()
  const localities = useLocalities(values.citySlug || undefined)
  const cityName = cities.data?.find((c) => c.slug === values.citySlug)?.name
  const localityName = localities.data?.find((l) => l.slug === values.localitySlug)?.name
  const pt = values.propertyType as PropertyType
  const headline = pt ? formatHeadline({ propertyType: pt, bedrooms: Number(values.bedrooms) || undefined }) : ''
  const suggestedTitle = headline && localityName ? `${headline} for ${values.transactionType === 'RENT' ? 'rent' : 'sale'} in ${localityName}` : ''

  async function run(fn: () => Promise<void>) {
    setBusy(true)
    setError(undefined)
    try {
      await fn()
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
    }
  }

  async function next() {
    const fields = STEPS[step]!.fields
    if (fields.length && !(await form.trigger([...fields], { shouldFocus: true }))) return

    const key = STEPS[step]!.key
    if (key === 'describe') {
      // All contract-required fields are known now → create or update the DRAFT.
      await run(async () => {
        const input = toInput(form.getValues(), draft?.version)
        const saved = draft ? await listingApi.update(draft.id, input) : await listingApi.create(input)
        setDraft({ id: saved.id!, version: saved.version })
        setStep(PHOTOS_STEP)
      })
      return
    }
    if (key === 'photos') {
      await run(async () => {
        if (draft && photosDirty) {
          const saved = await listingApi.setMedia(draft.id, photos.map((p) => ({ mediaId: p.media.id!, isCover: p.isCover })))
          setDraft({ id: saved.id!, version: saved.version })
          setPhotosDirty(false)
        }
        setStep(REVIEW_STEP)
      })
      return
    }
    setStep((s) => s + 1)
  }

  const submit = () =>
    run(async () => {
      if (!draft) return
      const refresh = () =>
        Promise.all([
          qc.invalidateQueries({ queryKey: ['me', 'properties'] }),
          qc.invalidateQueries({ queryKey: ['property', draft.id] }),
          qc.invalidateQueries({ queryKey: subscriptionKeys.mine() }),
        ])
      if (!canSubmit) {
        await refresh()
        navigate('/account/listings')
        return
      }
      await listingApi.submit(draft.id)
      sessionStorage.removeItem(DRAFT_KEY)
      await refresh()
      setSubmitted(true)
    })

  if (submitted) {
    return (
      <div className="mx-auto max-w-lg px-4 py-12">
        <EmptyState
          title="Sent for review 🎉"
          hint="Our team checks every listing before it goes live, usually within a day. You'll find its status in My listings."
          action={
            <div className="flex flex-wrap justify-center gap-2">
              <Link to="/account/listings"><Button>Go to My listings</Button></Link>
              <Button variant="secondary" onClick={() => navigate(0)}>Post another</Button>
            </div>
          }
        />
      </div>
    )
  }

  const current = STEPS[step]!
  const progress = ((step + 1) / STEPS.length) * 100

  return (
    <div className="bg-gradient-to-b from-primary-50 to-surface-50">
      <div className="mx-auto flex max-w-3xl flex-col gap-6 px-4 py-8">
        <header className="flex flex-col gap-3">
          <h1 className="text-display font-bold text-ink-900">{editing ? 'Edit your listing' : 'Post your property — free'}</h1>
          {existing?.status === 'REJECTED' && <RejectionNotice reason={existing.rejectionReason} note={existing.rejectionNote} />}
          <div className="h-1.5 overflow-hidden rounded-full bg-primary-100" aria-hidden>
            <div className="h-full rounded-full bg-gradient-to-r from-primary-600 to-accent-500 transition-all duration-300" style={{ width: `${progress}%` }} />
          </div>
          <ol className="flex gap-1 overflow-x-auto text-caption [scrollbar-width:none]" aria-label="Steps">
            {STEPS.map((s, i) => {
              // Can jump back freely; forward only up to photos once a draft exists.
              const reachable = i < step || (draft && i <= REVIEW_STEP && i <= Math.max(step, PHOTOS_STEP))
              return (
                <li key={s.key}>
                  <button
                    type="button"
                    disabled={!reachable || i === step}
                    aria-current={i === step ? 'step' : undefined}
                    onClick={() => setStep(i)}
                    className={cx(
                      'flex h-9 items-center gap-1.5 rounded-full px-3 font-semibold whitespace-nowrap transition',
                      i === step ? 'bg-primary-600 text-white' : i < step ? 'bg-white text-primary-600 hover:bg-primary-100' : 'text-ink-500',
                    )}
                  >
                    <span className={cx('flex size-5 items-center justify-center rounded-full text-[11px]', i === step ? 'bg-white/20' : 'bg-primary-50')}>
                      {i < step ? '✓' : i + 1}
                    </span>
                    {s.title}
                  </button>
                </li>
              )
            })}
          </ol>
        </header>

        <section className="rounded-lg bg-white p-5 shadow-card ring-1 ring-ink-900/5 md:p-8">
          <h2 className="mb-5 text-title font-bold text-ink-900">{current.title}</h2>
          <FormProvider {...form}>
            <form
              noValidate
              onSubmit={(e) => {
                e.preventDefault()
                if (current.key === 'review') void submit()
                else void next()
              }}
            >
              {current.key === 'basics' && <BasicsStep />}
              {current.key === 'details' && <DetailsStep />}
              {current.key === 'price' && <PriceStep />}
              {current.key === 'describe' && <DescribeStep suggestedTitle={suggestedTitle} />}
              {current.key === 'photos' && (
                <PhotosStep
                  photos={photos}
                  onChange={(p) => {
                    setPhotos(p)
                    setPhotosDirty(true)
                  }}
                />
              )}
              {current.key === 'review' && (
                <Review
                  values={values}
                  cityName={cityName}
                  localityName={localityName}
                  photos={photos}
                  onEdit={(key) => setStep(STEPS.findIndex((s) => s.key === key))}
                />
              )}

              {error !== undefined && (
                <p role="alert" className="mt-5 rounded-md bg-accent-50 p-3 text-meta text-danger-600">
                  {isPlanLimitError(error) ? <PlanLimitMessage error={error} /> : saveError(error)}
                </p>
              )}

              <div className="mt-8 flex items-center justify-between gap-3 border-t border-line-200 pt-5">
                <Button variant="ghost" disabled={step === 0 || busy} onClick={() => setStep((s) => s - 1)}>
                  ← Back
                </Button>
                <Button type="submit" size="lg" loading={busy}>
                  {current.key === 'review' ? (canSubmit ? (existing?.status === 'REJECTED' ? 'Resubmit for review' : 'Submit for review') : 'Save changes') : current.key === 'describe' ? 'Save & continue' : 'Next →'}
                </Button>
              </div>
            </form>
          </FormProvider>
        </section>
        {draft && !editing && <p className="text-center text-caption text-ink-500">Draft saved. You can finish later from My listings.</p>}
      </div>
    </div>
  )
}

function Review({
  values: v,
  cityName,
  localityName,
  photos,
  onEdit,
}: {
  values: PostForm
  cityName?: string
  localityName?: string
  photos: Photo[]
  onEdit: (step: (typeof STEPS)[number]['key']) => void
}) {
  const cover = photos.find((p) => p.isCover) ?? photos[0]
  const rows: Array<[string, string, (typeof STEPS)[number]['key']]> = [
    ['Type', `${PROPERTY_TYPE_LABEL[v.propertyType as PropertyType] ?? '-'} for ${v.transactionType === 'RENT' ? 'rent' : 'sale'}`, 'basics'],
    ['Location', [localityName, cityName].filter(Boolean).join(', '), 'basics'],
    ['Area', v.areaValue ? formatArea({ value: Number(v.areaValue), unit: v.areaUnit }) : '-', 'details'],
    ['Price', v.price ? `${formatPrice(Number(v.price), v.transactionType)}${v.priceNegotiable ? ' · Negotiable' : ''}` : '-', 'price'],
    ['Title', v.title, 'describe'],
    ['Photos', photos.length ? `${photos.length} photo${photos.length > 1 ? 's' : ''}` : 'No photos yet', 'photos'],
  ]
  return (
    <div className="flex flex-col gap-5">
      <div className="overflow-hidden rounded-lg border border-line-200">
        <div className="aspect-[16/7] bg-line-200">
          {cover && <img src={cover.media.urls?.card ?? cover.media.urls?.large} alt="" className="size-full object-cover" />}
        </div>
        <div className="p-4">
          <p className="text-price font-bold text-ink-900">{v.price && formatPrice(Number(v.price), v.transactionType)}</p>
          <p className="text-title font-semibold text-ink-900">{v.title}</p>
          <p className="text-meta text-ink-500">
            {formatHeadline({ propertyType: v.propertyType as PropertyType, bedrooms: Number(v.bedrooms) || undefined })} · {localityName}, {cityName}
          </p>
        </div>
      </div>
      <dl className="divide-y divide-line-200 rounded-lg border border-line-200">
        {rows.map(([k, val, key]) => (
          <div key={k} className="flex items-center justify-between gap-4 px-4 py-3">
            <dt className="w-24 shrink-0 text-meta text-ink-500">{k}</dt>
            <dd className="min-w-0 flex-1 truncate text-meta font-medium text-ink-900">{val}</dd>
            <button type="button" className="text-meta font-semibold text-primary-600" onClick={() => onEdit(key)}>Edit</button>
          </div>
        ))}
      </dl>
      {!photos.length && <p className="text-meta text-ink-500">Tip: listings with photos are easier for buyers to shortlist.</p>}
      <p className="text-caption text-ink-500">By submitting you confirm the details are accurate. Our team reviews each listing before it goes live.</p>
    </div>
  )
}
