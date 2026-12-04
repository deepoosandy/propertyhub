import type { ReactNode } from 'react'
import { Controller, useFormContext, useWatch } from 'react-hook-form'
import { useCities, useLocalities } from '@/features/locations'
import type { PropertyType } from '@/shared/api/types'
import { formatPrice, PROPERTY_TYPE_LABEL } from '@/shared/lib/format'
import { Chip, Input, Select, Textarea } from '@/shared/ui'
import { useAmenities } from './api'
import { AREA_UNITS, FACINGS, HAS_FLOORS, LAND, OWNERSHIP, OWNERSHIP_LABEL, RESIDENTIAL, type PostForm } from './schema'

const TYPES = Object.keys(PROPERTY_TYPE_LABEL) as PropertyType[]
const UNIT_LABEL = { SQFT: 'sq ft', SQYD: 'sq yd', SQM: 'sq m', ACRE: 'Acre', BIGHA: 'Bigha', BISWA: 'Biswa' } as const
const FURNISHING = [
  ['UNFURNISHED', 'Unfurnished'],
  ['SEMI_FURNISHED', 'Semi-furnished'],
  ['FURNISHED', 'Furnished'],
] as const

function Group({ label, error, children }: { label: string; error?: string; children: ReactNode }) {
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-2 text-meta font-medium text-ink-900">{label}</legend>
      {children}
      {error && <p className="text-meta text-danger-600">{error}</p>}
    </fieldset>
  )
}

/** Single-choice chip row bound to a string field ('' = none). */
function ChoiceChips({ name, options, allowNone = true }: { name: keyof PostForm; options: ReadonlyArray<readonly [string, string]>; allowNone?: boolean }) {
  const { control } = useFormContext<PostForm>()
  return (
    <Controller
      control={control}
      name={name}
      render={({ field }) => (
        <div className="flex flex-wrap gap-2">
          {options.map(([value, label]) => (
            <Chip
              key={value}
              selected={field.value === value}
              onClick={() => field.onChange(field.value === value && allowNone ? '' : value)}
            >
              {label}
            </Chip>
          ))}
        </div>
      )}
    />
  )
}

export function BasicsStep() {
  const { register, setValue, formState: { errors } } = useFormContext<PostForm>()
  const citySlug = useWatch<PostForm, 'citySlug'>({ name: 'citySlug' })
  const cities = useCities()
  const localities = useLocalities(citySlug || undefined)

  return (
    <div className="flex flex-col gap-6">
      <Group label="I want to">
        <ChoiceChips name="transactionType" allowNone={false} options={[['SALE', 'Sell'], ['RENT', 'Rent out']]} />
      </Group>
      <Group label="Property type" error={errors.propertyType?.message}>
        <ChoiceChips name="propertyType" allowNone={false} options={TYPES.map((t) => [t, PROPERTY_TYPE_LABEL[t]] as const)} />
      </Group>
      <div className="grid gap-4 sm:grid-cols-2">
        <Select
          label="City"
          error={errors.citySlug?.message}
          {...register('citySlug', { onChange: () => setValue('localitySlug', '') })}
        >
          <option value="">Select city</option>
          {cities.data?.map((c) => <option key={c.slug} value={c.slug}>{c.name}</option>)}
        </Select>
        <Select label="Locality" disabled={!citySlug} error={errors.localitySlug?.message} {...register('localitySlug')}>
          <option value="">{citySlug ? 'Select locality' : 'Choose a city first'}</option>
          {localities.data?.map((l) => <option key={l.slug} value={l.slug}>{l.name}</option>)}
        </Select>
      </div>
    </div>
  )
}

export function DetailsStep() {
  const { register, control, formState: { errors } } = useFormContext<PostForm>()
  const [type, tx] = useWatch<PostForm, ['propertyType', 'transactionType']>({ name: ['propertyType', 'transactionType'] })
  const pt = type as PropertyType
  const residential = RESIDENTIAL.includes(pt)
  const land = LAND.includes(pt)
  const amenities = useAmenities()

  return (
    <div className="flex flex-col gap-6">
      <div className="grid grid-cols-[1fr_auto] gap-3">
        <Input label={land ? 'Plot area' : 'Built-up area'} inputMode="decimal" placeholder="e.g. 1200" error={errors.areaValue?.message} {...register('areaValue')} />
        <Select label="Unit" className="w-32" {...register('areaUnit')}>
          {AREA_UNITS.map((u) => <option key={u} value={u}>{UNIT_LABEL[u]}</option>)}
        </Select>
      </div>

      {residential && (
        <div className="grid grid-cols-2 gap-3">
          <Input label="Bedrooms (BHK)" inputMode="numeric" error={errors.bedrooms?.message} {...register('bedrooms')} />
          <Input label="Bathrooms" inputMode="numeric" error={errors.bathrooms?.message} {...register('bathrooms')} />
        </div>
      )}
      {!residential && !land && (
        <Input label="Washrooms" inputMode="numeric" error={errors.bathrooms?.message} {...register('bathrooms')} />
      )}

      {(HAS_FLOORS.includes(pt) || residential) && (
        <div className="grid grid-cols-2 gap-3">
          {HAS_FLOORS.includes(pt) && <Input label="Floor number" inputMode="numeric" hint="0 = ground" error={errors.floorNumber?.message} {...register('floorNumber')} />}
          <Input label="Total floors" inputMode="numeric" error={errors.totalFloors?.message} {...register('totalFloors')} />
        </div>
      )}

      {!land && (
        <Group label="Furnishing">
          <ChoiceChips name="furnishing" options={FURNISHING} />
        </Group>
      )}

      <Group label="Facing">
        <ChoiceChips name="facing" options={FACINGS.map((f) => [f, f] as const)} />
      </Group>

      {tx === 'SALE' && !land && (
        <Group label="Possession">
          <ChoiceChips name="possessionStatus" options={[['READY', 'Ready to move'], ['UNDER_CONSTRUCTION', 'Under construction']]} />
        </Group>
      )}
      {tx === 'SALE' && (
        <Select label="Ownership" {...register('ownershipType')}>
          <option value="">Select (optional)</option>
          {OWNERSHIP.map((o) => <option key={o} value={o}>{OWNERSHIP_LABEL[o]}</option>)}
        </Select>
      )}
      {tx === 'RENT' && <Input label="Available from" type="date" {...register('availableFrom')} />}

      {!land && !!amenities.data?.length && (
        <Group label="Amenities">
          <Controller
            control={control}
            name="amenities"
            render={({ field }) => (
              <div className="flex flex-wrap gap-2">
                {amenities.data.map((a) => {
                  const on = field.value.includes(a.code ?? '')
                  return (
                    <Chip
                      key={a.code}
                      selected={on}
                      onClick={() => field.onChange(on ? field.value.filter((c) => c !== a.code) : [...field.value, a.code ?? ''])}
                    >
                      {a.label}
                    </Chip>
                  )
                })}
              </div>
            )}
          />
        </Group>
      )}
    </div>
  )
}

export function PriceStep() {
  const { register, formState: { errors } } = useFormContext<PostForm>()
  const [tx, price] = useWatch<PostForm, ['transactionType', 'price']>({ name: ['transactionType', 'price'] })
  const rent = tx === 'RENT'
  const preview = /^\d+$/.test(price) && Number(price) > 0 ? formatPrice(Number(price), tx) : undefined

  return (
    <div className="flex flex-col gap-5">
      <Input
        label={rent ? 'Monthly rent (₹)' : 'Expected price (₹)'}
        inputMode="numeric"
        placeholder={rent ? 'e.g. 18000' : 'e.g. 4500000'}
        error={errors.price?.message}
        hint={preview && <span className="font-semibold text-primary-600">{preview}</span>}
        {...register('price')}
      />
      <label className="flex min-h-11 items-center gap-3 text-body">
        <input type="checkbox" className="size-5 accent-primary-600" {...register('priceNegotiable')} />
        Price is negotiable
      </label>
      <div className="grid gap-3 sm:grid-cols-2">
        <Input label="Maintenance per month (₹, optional)" inputMode="numeric" error={errors.maintenanceMonthly?.message} {...register('maintenanceMonthly')} />
        {rent && <Input label="Security deposit (₹, optional)" inputMode="numeric" error={errors.securityDeposit?.message} {...register('securityDeposit')} />}
      </div>
    </div>
  )
}

export function DescribeStep({ suggestedTitle }: { suggestedTitle: string }) {
  const { register, setValue, formState: { errors } } = useFormContext<PostForm>()
  const [title, description] = useWatch<PostForm, ['title', 'description']>({ name: ['title', 'description'] })
  return (
    <div className="flex flex-col gap-5">
      <Input
        label="Listing title"
        maxLength={150}
        placeholder={suggestedTitle}
        error={errors.title?.message}
        hint={
          !title && suggestedTitle ? (
            <button type="button" className="font-semibold text-primary-600 underline" onClick={() => setValue('title', suggestedTitle, { shouldValidate: true })}>
              Use “{suggestedTitle}”
            </button>
          ) : (
            `${title.length}/150`
          )
        }
        {...register('title')}
      />
      <Textarea
        label="Description (optional)"
        rows={6}
        maxLength={5000}
        placeholder="What makes it special? Nearby schools, markets, road access, water supply…"
        error={errors.description?.message}
        hint={`${description.length}/5000`}
        {...register('description')}
      />
      <Input label="Address (optional)" error={errors.addressLine?.message} {...register('addressLine')} />
      <div className="grid gap-3 sm:grid-cols-2">
        <Input label="Landmark (optional)" error={errors.landmark?.message} {...register('landmark')} />
        <Input label="Pincode (optional)" inputMode="numeric" maxLength={6} error={errors.pincode?.message} {...register('pincode')} />
      </div>
    </div>
  )
}
