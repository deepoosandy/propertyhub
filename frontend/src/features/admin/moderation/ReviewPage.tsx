import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { RejectionNotice, useProperty } from '@/features/listings'
import type { PropertyDetail } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatArea, formatDate, formatHeadline, formatPrice, PROPERTY_TYPE_LABEL } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Badge, Button, ErrorState, Skeleton } from '@/shared/ui'
import { AdminNav } from '../AdminNav'
import { DecisionDialog } from './DecisionDialog'
import { ACTION_LABEL, DONE_LABEL, STATUS_LABEL, type ListingAction } from './labels'

/** Actions offered per status (contract: ModerationDecision transitions; the backend enforces them). */
function actionsFor(status: PropertyDetail['status']): ListingAction[] {
  if (status === 'PENDING_REVIEW') return ['APPROVE', 'REJECT']
  if (status === 'ACTIVE' || status === 'PAUSED') return ['SUSPEND']
  if (status === 'SUSPENDED') return ['REINSTATE']
  return []
}

function humanize(v: unknown): string {
  return String(v).replaceAll('_', ' ').toLowerCase().replace(/^./, (c) => c.toUpperCase())
}

function Fields({ p }: { p: PropertyDetail }) {
  const d = p.details
  const rows: Array<[string, string | undefined]> = [
    ['Type', p.propertyType && `${PROPERTY_TYPE_LABEL[p.propertyType]} for ${p.transactionType === 'RENT' ? 'rent' : 'sale'}`],
    ['Price', p.price !== undefined ? `${formatPrice(p.price, p.transactionType)}${d?.priceNegotiable ? ' · negotiable' : ''}` : undefined],
    ['Area', p.area && formatArea(p.area)],
    ['Location', [p.locality?.name, p.city?.name].filter(Boolean).join(', ')],
    ['Address', d?.addressLine],
    ['Landmark', d?.landmark],
    ['Pincode', d?.pincode],
    ['Bedrooms', p.bedrooms !== undefined ? String(p.bedrooms) : undefined],
    ['Bathrooms', d?.bathrooms !== undefined ? String(d.bathrooms) : undefined],
    ['Floor', d?.floorNumber !== undefined ? `${d.floorNumber}${d.totalFloors ? ` of ${d.totalFloors}` : ''}` : undefined],
    ['Furnishing', d?.furnishing && humanize(d.furnishing)],
    ['Facing', d?.facing],
    ['Possession', d?.possessionStatus && humanize(d.possessionStatus)],
    ['Available from', d?.availableFrom],
    ['Ownership', d?.ownershipType && humanize(d.ownershipType)],
    ['Maintenance', d?.maintenanceMonthly ? `₹${d.maintenanceMonthly.toLocaleString('en-IN')}/month` : undefined],
    ['Deposit', d?.securityDeposit ? formatPrice(d.securityDeposit) : undefined],
    ['Amenities', p.amenities?.map((a) => a.label).join(', ') || undefined],
    ['Published', p.publishedAt && formatDate(p.publishedAt)],
    ['Expires', p.expiresAt && formatDate(p.expiresAt)],
  ]
  return (
    <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2">
      {rows.filter((r): r is [string, string] => !!r[1]).map(([k, v]) => (
        <div key={k}>
          <dt className="text-caption text-ink-500">{k}</dt>
          <dd className="text-meta font-medium text-ink-900">{v}</dd>
        </div>
      ))}
    </dl>
  )
}

export function ReviewPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const listing = useProperty(id)
  const [action, setAction] = useState<ListingAction>()
  const p = listing.data
  useDocumentTitle(p?.title ? `Review: ${p.title}` : 'Review listing')

  if (listing.isPending) {
    return (
      <div className="mx-auto flex max-w-5xl flex-col gap-4 px-4 py-6" aria-busy>
        <Skeleton className="h-8 w-64" />
        <Skeleton className="h-48 w-full" />
      </div>
    )
  }
  if (listing.isError || !p || !id) {
    return (
      <div className="mx-auto max-w-5xl px-4 py-6">
        <AdminNav />
        <ErrorState message={errorMessage(listing.error)} onRetry={() => void listing.refetch()} />
      </div>
    )
  }

  const images = p.images ?? []
  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-5 px-4 py-6 pb-28 md:pb-6">
      <AdminNav />
      <Link to="/admin/moderation" className="text-meta font-semibold text-primary-600">← Back to queue</Link>

      <header className="flex flex-col gap-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="rounded-sm bg-line-200 px-2 py-0.5 text-caption font-semibold text-ink-700">{p.status && STATUS_LABEL[p.status]}</span>
          <span className="text-caption text-ink-500">Version {p.version}</span>
        </div>
        <h1 className="text-display font-bold text-ink-900">{p.title}</h1>
        <p className="text-meta text-ink-500">{formatHeadline(p)} · {[p.locality?.name, p.city?.name].filter(Boolean).join(', ')}</p>
      </header>

      {p.status === 'REJECTED' && <RejectionNotice reason={p.rejectionReason} note={p.rejectionNote} />}

      <section aria-label="Photos">
        <h2 className="mb-2 text-title font-semibold text-ink-900">Photos ({images.length})</h2>
        {images.length === 0 ? (
          <p className="rounded-md bg-accent-50 p-3 text-meta text-ink-700">No photos uploaded.</p>
        ) : (
          <ul className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-4">
            {images.map((m, i) => (
              <li key={m.id ?? i} className="relative overflow-hidden rounded-md bg-line-200">
                <a href={m.urls?.large ?? m.urls?.card} target="_blank" rel="noreferrer">
                  <img src={m.urls?.card ?? m.urls?.thumb} alt={`Photo ${i + 1}${m.caption ? `: ${m.caption}` : ''}`} loading="lazy" className="aspect-[4/3] w-full object-cover" />
                </a>
                {m.isCover && <span className="absolute top-1 left-1 rounded-sm bg-primary-600 px-2 py-0.5 text-caption font-semibold text-white">Cover</span>}
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="rounded-lg border border-line-200 bg-white p-4">
        <h2 className="mb-3 text-title font-semibold text-ink-900">Details</h2>
        <Fields p={p} />
      </section>

      {p.description && (
        <section className="rounded-lg border border-line-200 bg-white p-4">
          <h2 className="mb-2 text-title font-semibold text-ink-900">Description</h2>
          <p className="whitespace-pre-line text-meta text-ink-700">{p.description}</p>
        </section>
      )}

      {p.poster && (
        <section className="rounded-lg border border-line-200 bg-white p-4">
          <h2 className="mb-2 text-title font-semibold text-ink-900">Posted by</h2>
          <p className="font-semibold text-ink-900">{p.poster.name ?? 'Unknown'} · {p.poster.type === 'BROKER' ? 'Broker' : 'Owner'}</p>
          <div className="flex flex-wrap items-center gap-2">
            {p.poster.type === 'BROKER' && (p.poster.brokerVerified ? <Badge tone="verified">✔ Verified</Badge> : <span className="text-meta text-danger-600">Not verified</span>)}
            {p.poster.agencyName && <span className="text-meta text-ink-500">{p.poster.agencyName}</span>}
          </div>
        </section>
      )}

      {actionsFor(p.status).length > 0 && (
        <div className="fixed inset-x-0 bottom-16 z-10 flex gap-2 border-t border-line-200 bg-white p-3 md:static md:border-0 md:bg-transparent md:p-0">
          {actionsFor(p.status).map((a) => (
            <Button key={a} variant={a === 'REJECT' || a === 'SUSPEND' ? 'secondary' : 'primary'} className="flex-1 md:flex-none" onClick={() => setAction(a)}>
              {ACTION_LABEL[a]}
            </Button>
          ))}
        </div>
      )}

      {action && (
        <DecisionDialog
          action={action}
          publicId={id}
          version={p.version}
          onClose={() => setAction(undefined)}
          onReload={() => {
            setAction(undefined)
            void listing.refetch()
          }}
          onDone={(a) => navigate('/admin/moderation', { state: { done: `${DONE_LABEL[a]}: ${p.title}` } })}
        />
      )}
    </div>
  )
}
