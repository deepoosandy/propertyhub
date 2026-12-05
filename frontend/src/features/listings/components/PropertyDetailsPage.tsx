import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { EnquirySheet } from '@/features/enquiries'
import { ApiError } from '@/shared/api/http'
import type { PropertyDetail } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatArea, formatHeadline, formatPosted, formatPrice } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Badge, Button, EmptyState, ErrorState, Skeleton } from '@/shared/ui'
import { useProperty } from '../api'
import { ContactActions } from './ContactActions'
import { Gallery } from './Gallery'
import { ShortlistButton } from '../shortlist/ShortlistButton'

const CLOSED_STATUS: Partial<Record<NonNullable<PropertyDetail['status']>, string>> = {
  SOLD: 'This property has been sold.',
  RENTED: 'This property has been rented out.',
  EXPIRED: 'This listing has expired.',
}

const LABEL = {
  UNFURNISHED: 'Unfurnished',
  SEMI_FURNISHED: 'Semi-furnished',
  FURNISHED: 'Furnished',
} as const

/** `{slug}-{publicId}` → publicId (ULIDs contain no hyphen). */
function publicIdFrom(slugId: string | undefined): string | undefined {
  return slugId?.split('-').pop() || undefined
}

function Facts({ p }: { p: PropertyDetail }) {
  const d = p.details
  const facts: Array<[string, string | undefined]> = [
    ['Area', p.area && formatArea(p.area)],
    ['Bedrooms', p.bedrooms ? String(p.bedrooms) : undefined],
    ['Bathrooms', d?.bathrooms ? String(d.bathrooms) : undefined],
    ['Furnishing', d?.furnishing ? LABEL[d.furnishing] : undefined],
    ['Floor', d?.floorNumber !== undefined ? `${d.floorNumber}${d.totalFloors ? ` of ${d.totalFloors}` : ''}` : undefined],
    ['Facing', d?.facing ? String(d.facing).replaceAll('_', ' ').toLowerCase() : undefined],
    ['Possession', d?.possessionStatus ? String(d.possessionStatus).replaceAll('_', ' ').toLowerCase() : undefined],
    ['Maintenance', d?.maintenanceMonthly ? `₹${d.maintenanceMonthly.toLocaleString('en-IN')}/month` : undefined],
    ['Deposit', d?.securityDeposit ? formatPrice(d.securityDeposit) : undefined],
  ]
  const shown = facts.filter((f): f is [string, string] => !!f[1])
  return (
    <dl className="grid grid-cols-2 gap-x-4 gap-y-3 sm:grid-cols-3">
      {shown.map(([k, v]) => (
        <div key={k}>
          <dt className="text-caption text-ink-500">{k}</dt>
          <dd className="text-meta font-medium text-ink-900 first-letter:uppercase">{v}</dd>
        </div>
      ))}
    </dl>
  )
}

export function PropertyDetailsPage() {
  const { city, locality, slugId } = useParams()
  const publicId = publicIdFrom(slugId)
  const query = useProperty(publicId)
  const [enquireOpen, setEnquireOpen] = useState(false)
  const [showAllAmenities, setShowAllAmenities] = useState(false)
  const [expanded, setExpanded] = useState(false)
  const p = query.data

  const place = p ? [p.locality?.name, p.city?.name].filter(Boolean).join(', ') : ''
  const purpose = p?.transactionType === 'RENT' ? 'Rent' : 'Sale'
  useDocumentTitle(
    p && `${formatHeadline(p)} for ${purpose} in ${place}${p.price !== undefined ? ` – ${formatPrice(p.price, p.transactionType)}` : ''}`,
  )

  if (query.isPending) {
    return (
      <div className="mx-auto max-w-6xl md:p-6" aria-busy>
        <Skeleton className="aspect-[4/3] w-full rounded-none md:w-3/5 md:rounded-md" />
        <div className="flex flex-col gap-3 p-4">
          <Skeleton className="h-7 w-32" />
          <Skeleton className="h-6 w-3/4" />
          <Skeleton className="h-4 w-1/2" />
        </div>
      </div>
    )
  }

  if (query.isError || !p || !publicId) {
    if (query.error instanceof ApiError && query.error.status === 404) {
      return (
        <EmptyState
          title="This listing is no longer available"
          action={
            <Link to={`/${city}/search${locality && locality !== 'all' ? `?localities=${locality}` : ''}`}>
              <Button variant="secondary">See similar properties</Button>
            </Link>
          }
        />
      )
    }
    return <ErrorState message={errorMessage(query.error)} onRetry={() => void query.refetch()} />
  }

  const closedMessage = p.status ? CLOSED_STATUS[p.status] : undefined
  // Address fields are present only when the poster chose to share them; never invented.
  const address = [p.details?.addressLine, p.details?.landmark && `Near ${p.details.landmark}`, p.details?.pincode]
    .filter(Boolean)
    .join(', ')
  const amenities = p.amenities ?? []
  const visibleAmenities = showAllAmenities ? amenities : amenities.slice(0, 6)
  const title = p.title ?? formatHeadline(p)
  const contact = (layout: 'bar' | 'stack') => (
    <ContactActions
      publicId={publicId}
      title={title}
      disabled={!!closedMessage}
      onEnquire={() => setEnquireOpen(true)}
      layout={layout}
    />
  )

  return (
    <div className="mx-auto max-w-6xl pb-24 md:grid md:grid-cols-[3fr_2fr] md:gap-6 md:p-6 md:pb-6">
      <div>
        <Gallery images={p.images ?? []} title={title} />
        {closedMessage && (
          <p role="status" className="bg-line-200 px-4 py-2 text-meta text-ink-900 md:mt-3 md:rounded-sm">
            {closedMessage}
          </p>
        )}

        <section className="flex flex-col gap-1 p-4 md:px-0">
          <p className="text-price font-bold text-ink-900">
            {p.price !== undefined && formatPrice(p.price, p.transactionType)}
            {p.details?.priceNegotiable && <span className="ml-2 text-meta font-normal text-ink-500">Negotiable</span>}
          </p>
          <div className="flex items-start justify-between gap-3">
            <h1 className="text-display font-bold text-ink-900">{title}</h1>
            {p.status === 'ACTIVE' && <ShortlistButton id={publicId} saved={!!p.isShortlisted} variant="inline" className="shrink-0" />}
          </div>
          <p className="text-meta text-ink-500">
            {formatHeadline(p)} for {purpose} · {place}
          </p>
          {p.publishedAt && <p className="text-caption text-ink-500">{formatPosted(p.publishedAt)}</p>}
          {address && <p className="text-meta text-ink-700">{address}</p>}
        </section>

        <section className="border-t border-line-200 p-4 md:px-0">
          <Facts p={p} />
        </section>

        {amenities.length > 0 && (
          <section className="border-t border-line-200 p-4 md:px-0">
            <h2 className="mb-2 text-title font-semibold text-ink-900">Amenities</h2>
            <ul className="flex flex-wrap gap-2">
              {visibleAmenities.map((a) => (
                <li key={a.code} className="rounded-full border border-line-200 bg-white px-3 py-1 text-meta">
                  {a.label}
                </li>
              ))}
            </ul>
            {amenities.length > 6 && !showAllAmenities && (
              <button type="button" className="mt-2 text-meta text-primary-600" onClick={() => setShowAllAmenities(true)}>
                +{amenities.length - 6} more
              </button>
            )}
          </section>
        )}

        {p.description && (
          <section className="border-t border-line-200 p-4 md:px-0">
            <h2 className="mb-2 text-title font-semibold text-ink-900">About this property</h2>
            <p className={expanded ? 'whitespace-pre-line' : 'line-clamp-5 whitespace-pre-line'}>{p.description}</p>
            {!expanded && p.description.length > 300 && (
              <button type="button" className="mt-1 text-meta text-primary-600" onClick={() => setExpanded(true)}>
                Read more
              </button>
            )}
          </section>
        )}

        {p.poster && (
          <section className="border-t border-line-200 p-4 md:hidden">
            <Poster poster={p.poster} />
          </section>
        )}
      </div>

      {/* Desktop: sticky contact card */}
      <aside className="hidden md:block">
        <div className="sticky top-20 flex flex-col gap-4 rounded-md bg-white p-4 shadow-card">
          <p className="text-price font-bold text-ink-900">{p.price !== undefined && formatPrice(p.price, p.transactionType)}</p>
          {p.poster && <Poster poster={p.poster} />}
          {contact('stack')}
        </div>
      </aside>

      {/* Mobile: sticky contact bar */}
      <div className="fixed inset-x-0 bottom-0 z-10 border-t border-line-200 bg-white p-2 pb-[max(0.5rem,env(safe-area-inset-bottom))] md:hidden">
        {contact('bar')}
      </div>

      <EnquirySheet
        open={enquireOpen}
        onClose={() => setEnquireOpen(false)}
        publicId={publicId}
        posterName={p.poster?.name?.trim() || undefined}
      />
    </div>
  )
}

function Poster({ poster }: { poster: NonNullable<PropertyDetail['poster']> }) {
  // The API omits `name` when the poster has not set one (null is dropped from JSON): show the role alone.
  const role = poster.type === 'BROKER' ? 'Broker' : 'Owner'
  const name = poster.name?.trim()
  return (
    <div className="flex flex-col gap-1">
      <p className="text-meta text-ink-500">Posted by</p>
      <p className="text-body font-semibold text-ink-900">
        {name ? `${name} · ${role}` : role}
      </p>
      <div className="flex flex-wrap items-center gap-2">
        {poster.brokerVerified && <Badge tone="verified">✔ Verified</Badge>}
        {poster.agencyName && <span className="text-meta text-ink-500">{poster.agencyName}</span>}
      </div>
    </div>
  )
}
