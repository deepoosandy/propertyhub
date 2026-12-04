import { z } from 'zod'
import type { AreaUnit, Furnishing, PropertyDetail, PropertyInput, PropertyType } from '@/shared/api/types'

// Which inputs to *show* per property type (UI only; the backend owns validation rules).
export const RESIDENTIAL: PropertyType[] = ['APARTMENT', 'INDEPENDENT_HOUSE', 'VILLA', 'BUILDER_FLOOR']
export const LAND: PropertyType[] = ['PLOT', 'AGRICULTURAL_LAND']
export const HAS_FLOORS: PropertyType[] = ['APARTMENT', 'BUILDER_FLOOR', 'OFFICE', 'SHOP', 'SHOWROOM']

export const AREA_UNITS: AreaUnit[] = ['SQFT', 'SQYD', 'SQM', 'ACRE', 'BIGHA', 'BISWA']
export const FACINGS = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'] as const
export const OWNERSHIP = ['FREEHOLD', 'LEASEHOLD', 'POWER_OF_ATTORNEY', 'CO_OPERATIVE'] as const
export const OWNERSHIP_LABEL: Record<(typeof OWNERSHIP)[number], string> = {
  FREEHOLD: 'Freehold',
  LEASEHOLD: 'Leasehold',
  POWER_OF_ATTORNEY: 'Power of attorney',
  CO_OPERATIVE: 'Co-operative society',
}

const optInt = (max?: number) =>
  z
    .string()
    .trim()
    .refine((v) => v === '' || (/^\d+$/.test(v) && (max === undefined || Number(v) <= max)), {
      message: max === undefined ? 'Enter a whole number' : `Enter a number from 0 to ${max}`,
    })

// Mirrors PropertyInput constraints from docs/api-contract.yaml.
export const postSchema = z.object({
  transactionType: z.enum(['SALE', 'RENT']),
  propertyType: z.string().min(1, 'Choose a property type'),
  citySlug: z.string().min(1, 'Choose a city'),
  localitySlug: z.string().min(1, 'Choose a locality'),
  bedrooms: optInt(20),
  bathrooms: optInt(20),
  areaValue: z
    .string()
    .trim()
    .refine((v) => /^\d+(\.\d{1,2})?$/.test(v) && Number(v) > 0, 'Enter the area, e.g. 1200'),
  areaUnit: z.enum(['SQFT', 'SQYD', 'SQM', 'ACRE', 'BIGHA', 'BISWA']),
  floorNumber: optInt(),
  totalFloors: optInt(),
  furnishing: z.string(),
  facing: z.string(),
  possessionStatus: z.string(),
  availableFrom: z.string(),
  ownershipType: z.string(),
  amenities: z.array(z.string()),
  price: z
    .string()
    .trim()
    .refine((v) => /^\d+$/.test(v) && Number(v) >= 1, 'Enter the price in rupees'),
  priceNegotiable: z.boolean(),
  maintenanceMonthly: optInt(),
  securityDeposit: optInt(),
  title: z.string().trim().min(10, 'Title must be at least 10 characters').max(150, 'Title can be at most 150 characters'),
  description: z.string().max(5000, 'Description can be at most 5000 characters'),
  addressLine: z.string().max(300, 'Address can be at most 300 characters'),
  landmark: z.string().max(150, 'Landmark can be at most 150 characters'),
  pincode: z.string().trim().refine((v) => v === '' || /^\d{6}$/.test(v), 'Enter a 6-digit pincode'),
})

export type PostForm = z.infer<typeof postSchema>

export const STEPS = [
  { key: 'basics', title: 'Basics', fields: ['transactionType', 'propertyType', 'citySlug', 'localitySlug'] },
  {
    key: 'details',
    title: 'Details',
    fields: ['bedrooms', 'bathrooms', 'areaValue', 'areaUnit', 'floorNumber', 'totalFloors', 'furnishing', 'facing', 'possessionStatus', 'availableFrom', 'ownershipType', 'amenities'],
  },
  { key: 'price', title: 'Price', fields: ['price', 'priceNegotiable', 'maintenanceMonthly', 'securityDeposit'] },
  { key: 'describe', title: 'Description', fields: ['title', 'description', 'addressLine', 'landmark', 'pincode'] },
  { key: 'photos', title: 'Photos', fields: [] },
  { key: 'review', title: 'Review', fields: [] },
] as const satisfies ReadonlyArray<{ key: string; title: string; fields: ReadonlyArray<keyof PostForm> }>

export const EMPTY_FORM: PostForm = {
  transactionType: 'SALE',
  propertyType: '',
  citySlug: '',
  localitySlug: '',
  bedrooms: '',
  bathrooms: '',
  areaValue: '',
  areaUnit: 'SQFT',
  floorNumber: '',
  totalFloors: '',
  furnishing: '',
  facing: '',
  possessionStatus: '',
  availableFrom: '',
  ownershipType: '',
  amenities: [],
  price: '',
  priceNegotiable: false,
  maintenanceMonthly: '',
  securityDeposit: '',
  title: '',
  description: '',
  addressLine: '',
  landmark: '',
  pincode: '',
}

const num = (v: string) => (v.trim() === '' ? undefined : Number(v))
const str = (v: string) => (v.trim() === '' ? undefined : v.trim())

/** Form → contract payload. Fields hidden for the chosen type are dropped, not sent as stale values. */
export function toInput(f: PostForm, version?: number): PropertyInput {
  const type = f.propertyType as PropertyType
  const residential = RESIDENTIAL.includes(type)
  const land = LAND.includes(type)
  const floors = HAS_FLOORS.includes(type)
  const rent = f.transactionType === 'RENT'
  return {
    transactionType: f.transactionType,
    propertyType: type,
    title: f.title.trim(),
    description: str(f.description),
    citySlug: f.citySlug,
    localitySlug: f.localitySlug,
    addressLine: str(f.addressLine),
    landmark: str(f.landmark),
    pincode: str(f.pincode),
    showExactLocation: false,
    price: Number(f.price),
    priceNegotiable: f.priceNegotiable,
    maintenanceMonthly: num(f.maintenanceMonthly),
    securityDeposit: rent ? num(f.securityDeposit) : undefined,
    area: { value: Number(f.areaValue), unit: f.areaUnit },
    bedrooms: residential ? num(f.bedrooms) : undefined,
    bathrooms: land ? undefined : num(f.bathrooms),
    floorNumber: floors ? num(f.floorNumber) : undefined,
    totalFloors: floors || residential ? num(f.totalFloors) : undefined,
    furnishing: land ? undefined : ((str(f.furnishing) as Furnishing | undefined) ?? undefined),
    facing: (str(f.facing) as PropertyInput['facing']) ?? undefined,
    possessionStatus: rent || land ? undefined : ((str(f.possessionStatus) as PropertyInput['possessionStatus']) ?? undefined),
    availableFrom: rent ? str(f.availableFrom) : undefined,
    ownershipType: rent ? undefined : ((str(f.ownershipType) as PropertyInput['ownershipType']) ?? undefined),
    amenities: land ? [] : f.amenities,
    version,
  }
}

const s = (v: number | string | undefined | null) => (v === undefined || v === null ? '' : String(v))

/** Existing listing → form (for "continue editing"). */
export function fromDetail(p: PropertyDetail): PostForm {
  const d = p.details
  return {
    ...EMPTY_FORM,
    transactionType: p.transactionType ?? 'SALE',
    propertyType: p.propertyType ?? '',
    citySlug: d?.citySlug ?? p.city?.slug ?? '',
    localitySlug: d?.localitySlug ?? p.locality?.slug ?? '',
    bedrooms: s(d?.bedrooms ?? p.bedrooms),
    bathrooms: s(d?.bathrooms),
    areaValue: s(p.area?.value),
    areaUnit: p.area?.unit ?? 'SQFT',
    floorNumber: s(d?.floorNumber),
    totalFloors: s(d?.totalFloors),
    furnishing: d?.furnishing ?? '',
    facing: d?.facing ?? '',
    possessionStatus: d?.possessionStatus ?? '',
    availableFrom: d?.availableFrom ?? '',
    ownershipType: d?.ownershipType ?? '',
    amenities: d?.amenities ?? p.amenities?.map((a) => a.code ?? '').filter(Boolean) ?? [],
    price: s(p.price),
    priceNegotiable: !!d?.priceNegotiable,
    maintenanceMonthly: s(d?.maintenanceMonthly),
    securityDeposit: s(d?.securityDeposit),
    title: p.title ?? '',
    description: p.description ?? '',
    addressLine: d?.addressLine ?? '',
    landmark: d?.landmark ?? '',
    pincode: d?.pincode ?? '',
  }
}
