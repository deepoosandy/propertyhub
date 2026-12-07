import { ApiError, NetworkError } from '@/shared/api/http'

/** Labels for contract field names seen in VALIDATION_FAILED `errors[].field`; features can add more. */
const FIELD_LABELS: Record<string, string> = {
  title: 'Title',
  description: 'Description',
  price: 'Price',
  area: 'Area',
  'area.value': 'Area',
  'area.unit': 'Area unit',
  citySlug: 'City',
  city: 'City',
  localitySlug: 'Locality',
  localities: 'Localities',
  addressLine: 'Address',
  pincode: 'Pincode',
  bedrooms: 'Bedrooms',
  bathrooms: 'Bathrooms',
  minPrice: 'Minimum price',
  maxPrice: 'Maximum price',
  minAreaSqft: 'Minimum area',
  maxAreaSqft: 'Maximum area',
  q: 'Search text',
  page: 'Page',
  size: 'Page size',
  reasonCode: 'Reason',
  note: 'Note',
  phone: 'Mobile number',
  code: 'OTP',
  fullName: 'Name',
  email: 'Email',
}

/** camelCase / dotted field → "Floor number" when no label is known. */
function humanize(field: string): string {
  const last = field.split('.').pop()!.replace(/\[\d+\]/g, '')
  const words = last.replace(/([a-z])([A-Z])/g, '$1 $2').toLowerCase()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

interface FieldProblem {
  field?: string
  code?: string
  message?: string
}

function fieldSentence(e: FieldProblem, labels: Record<string, string>): string {
  // List elements (`operatingCities[0]`) use the list's label.
  const key = e.field?.replace(/\[\d+\]$/, '')
  const label = e.field ? (labels[e.field] ?? FIELD_LABELS[e.field] ?? (key && (labels[key] ?? FIELD_LABELS[key])) ?? humanize(e.field)) : 'A value'
  switch (e.code) {
    case 'REQUIRED':
    case 'NOT_NULL':
      return `${label} is required.`
    case 'NOT_BLANK':
      return `${label} can't be empty.`
    case 'TYPE_MISMATCH':
      return `${label} has an invalid value.`
    case 'SIZE':
      return `${label} is too short or too long.`
    case 'MIN':
    case 'MAX':
    case 'RANGE':
    case 'POSITIVE':
      return `${label} is out of the allowed range.`
    case 'PATTERN':
      return `${label} is not in the right format.`
    case 'MAX_RESULT_WINDOW':
      return "That's too far down the list. Narrow your filters to see more."
    default:
      return e.message ? `${label}: ${e.message}` : `${label} is invalid.`
  }
}

// Global copy: docs/design/design-system.md §5. Feature codes override via `byCode`;
// VALIDATION_FAILED lists one readable sentence per invalid field (`fieldLabels` adds feature labels).
export function errorMessage(error: unknown, byCode: Record<string, string> = {}, fieldLabels: Record<string, string> = {}): string {
  if (error instanceof NetworkError) {
    return "You're offline or the network is slow. Check your connection and retry."
  }
  if (error instanceof ApiError) {
    if (error.code && byCode[error.code]) return byCode[error.code]!
    if (error.code === 'VALIDATION_FAILED') {
      const seen = new Set<string>()
      const sentences = (error.problem?.errors ?? [])
        .filter((e) => {
          const key = e.field ?? ''
          if (seen.has(key)) return false
          seen.add(key)
          return true
        })
        .map((e) => fieldSentence(e, fieldLabels))
      return sentences.length ? sentences.join(' ') : 'Some details are invalid. Please check and try again.'
    }
    if (error.status === 401) return 'Please log in to continue.'
    if (error.status === 403) return "You don't have access to this."
    if (error.status === 404) return 'This page or listing no longer exists.'
    if (error.status === 429) return 'Too many attempts. Please wait a minute and try again.'
  }
  return 'Something went wrong on our side. Please try again.'
}

/** VALIDATION_FAILED `errors[]` → { field: readable message } (first per field), for inline form errors. */
export function fieldErrors(error: unknown, fieldLabels: Record<string, string> = {}): Record<string, string> {
  const out: Record<string, string> = {}
  if (!(error instanceof ApiError)) return out
  for (const e of error.problem?.errors ?? []) {
    if (e.field && !out[e.field]) out[e.field] = fieldSentence(e, fieldLabels)
  }
  return out
}
