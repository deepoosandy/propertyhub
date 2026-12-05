import { Link } from 'react-router'
import type { PropertySummary } from '@/shared/api/types'
import { formatArea, formatHeadline, formatPosted, formatPrice, propertyPath } from '@/shared/lib/format'
import { Badge } from '@/shared/ui'
import { ShortlistButton } from '../shortlist/ShortlistButton'

export function PropertyCard({ property: p, showSave = true }: { property: PropertySummary; showSave?: boolean }) {
  const place = [p.locality?.name, p.city?.name].filter(Boolean).join(', ')
  return (
    <article className="group relative overflow-hidden rounded-lg border border-line-200 bg-white shadow-card transition hover:-translate-y-1 hover:border-primary-500 hover:shadow-lg hover:shadow-primary-900/10">
      <Link to={propertyPath(p)} className="block focus-visible:outline-offset-[-2px]">
        <div className="relative aspect-[16/10] overflow-hidden bg-line-200">
          {p.coverImageUrl && (
            <img src={p.coverImageUrl} alt="" loading="lazy" decoding="async" className="size-full object-cover transition duration-300 group-hover:scale-[1.03]" />
          )}
          {p.transactionType && (
            <span className="absolute bottom-2 left-2 rounded-sm bg-white/90 px-2 py-0.5 text-caption font-semibold text-ink-900 backdrop-blur">
              {p.transactionType === 'RENT' ? 'For rent' : 'For sale'}
            </span>
          )}
          {p.isFeatured && (
            <span className="absolute top-2 left-2">
              <Badge tone="featured">★ Featured</Badge>
            </span>
          )}
        </div>
        <div className="flex flex-col gap-1 p-4">
          {p.price !== undefined && (
            <p className="text-price font-bold text-ink-900">{formatPrice(p.price, p.transactionType)}</p>
          )}
          <h3 className="truncate text-title font-semibold text-ink-900">{p.title ?? formatHeadline(p)}</h3>
          <p className="truncate text-meta text-ink-500">
            {formatHeadline(p)}
            {place && ` · ${place}`}
          </p>
          <p className="text-meta text-ink-500">
            {p.area && formatArea(p.area)}
            {p.posterType && ` · ${p.posterType === 'OWNER' ? 'Owner' : 'Broker'}`}
          </p>
          {p.publishedAt && <p className="text-caption text-ink-500">{formatPosted(p.publishedAt)}</p>}
        </div>
      </Link>
      {showSave && p.id && p.status === 'ACTIVE' && (
        <ShortlistButton id={p.id} saved={!!p.isShortlisted} className="absolute top-2 right-2" />
      )}
    </article>
  )
}

export function PropertyCardSkeleton() {
  return (
    <div className="overflow-hidden rounded-lg border border-line-200 bg-white shadow-card" aria-hidden>
      <div className="aspect-[16/10] animate-pulse bg-line-200" />
      <div className="flex flex-col gap-2 p-3">
        <div className="h-6 w-24 animate-pulse rounded-sm bg-line-200" />
        <div className="h-5 w-3/4 animate-pulse rounded-sm bg-line-200" />
        <div className="h-4 w-1/2 animate-pulse rounded-sm bg-line-200" />
      </div>
    </div>
  )
}
