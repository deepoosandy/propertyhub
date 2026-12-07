import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router'
import { hasRole, useAuth } from '@/features/auth'
import type { Enquiry, PropertyStatus, PropertySummary } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { formatAgo, formatHeadline, formatPhone, formatPrice, phoneDigits, propertyPath } from '@/shared/lib/format'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Badge, Button, EmptyState, ErrorState, PhoneIcon, Skeleton, Tabs } from '@/shared/ui'
import { useEnquiryInbox } from '../api'
import { APP_NAME } from '@/shared/config/brand'

type Box = 'received' | 'sent'

const STATUS_LABEL: Partial<Record<PropertyStatus, string>> = {
  SOLD: 'Sold',
  RENTED: 'Rented',
  EXPIRED: 'Expired',
  PAUSED: 'Paused',
  SUSPENDED: 'Unavailable',
}
const CHANNEL_TEXT: Record<string, string> = {
  CALL_CLICK: 'Tapped Call on your listing',
  WHATSAPP_CLICK: 'Tapped WhatsApp on your listing',
}
const CHANNEL_LABEL: Record<string, string> = { FORM: 'Enquiry form', CALL_CLICK: 'Call click', WHATSAPP_CLICK: 'WhatsApp click' }

const priceOf = (p: PropertySummary) => (p.price !== undefined ? formatPrice(p.price, p.transactionType) : '')
const inactive = (p: PropertySummary | undefined) => !p || (p.status !== undefined && p.status !== 'ACTIVE')

function Message({ text, lines }: { text: string; lines: 2 | 3 }) {
  const [open, setOpen] = useState(false)
  return (
    <div>
      <p className={open ? 'whitespace-pre-line text-body text-ink-700' : `${lines === 2 ? 'line-clamp-2' : 'line-clamp-3'} text-body text-ink-700`}>“{text}”</p>
      {!open && text.length > 120 && (
        <button type="button" className="h-8 text-meta text-primary-600" onClick={() => setOpen(true)}>More</button>
      )}
    </div>
  )
}

function ReceivedCard({ e, showLead }: { e: Enquiry; showLead: boolean }) {
  const name = e.buyerName || (e.buyerPhone ? formatPhone(e.buyerPhone) : 'Buyer')
  const p = e.property
  const digits = e.buyerPhone ? phoneDigits(e.buyerPhone) : ''
  const wa = `Hi ${e.buyerName ?? ''}, regarding your enquiry for ${p?.title ?? 'the property'} on ${APP_NAME}.`.replace(/\s+,/, ',')
  const status = p?.status ? STATUS_LABEL[p.status] : undefined
  return (
    <article aria-label={name} className="flex flex-col gap-2 rounded-md border border-line-200 bg-white p-4 md:grid md:grid-cols-[200px_1fr_auto] md:items-start md:gap-4">
      <div className="flex flex-col">
        <div className="flex items-baseline justify-between gap-2 md:flex-col">
          <h2 className="text-title font-semibold text-ink-900">{name}</h2>
          {e.createdAt && <time dateTime={e.createdAt} className="text-meta text-ink-500">{formatAgo(e.createdAt)}</time>}
        </div>
        {e.buyerPhone && <p className="text-meta text-ink-700">{formatPhone(e.buyerPhone)}</p>}
      </div>
      <div className="flex min-w-0 flex-col gap-2">
        {e.message ? <Message text={e.message} lines={3} /> : <p className="text-body text-ink-700">{CHANNEL_TEXT[e.channel ?? ''] ?? 'Enquired about your listing'}</p>}
        {p ? (
          <Link to={propertyPath(p)} className="flex items-center gap-3 border-t border-line-200 pt-2">
            {p.coverImageUrl ? <img src={p.coverImageUrl} alt="" loading="lazy" className="size-14 shrink-0 rounded-sm object-cover" /> : <span aria-hidden className="size-14 shrink-0 rounded-sm bg-line-200" />}
            <span className="min-w-0">
              <span className="flex items-center gap-2 text-meta font-semibold text-ink-900">
                {priceOf(p)} · {formatHeadline(p)} {status && <Badge>{status}</Badge>}
              </span>
              <span className="block truncate text-meta text-ink-500">{p.locality?.name ?? p.city?.name}</span>
            </span>
          </Link>
        ) : (
          <p className="border-t border-line-200 pt-2 text-meta text-ink-500">Listing deleted</p>
        )}
        <p className="text-caption text-ink-500">via {CHANNEL_LABEL[e.channel ?? ''] ?? 'Enquiry'}</p>
      </div>
      <div className="flex flex-col gap-2">
        {digits && (
          <div className="grid grid-cols-2 gap-2 md:grid-cols-1">
            <a href={`tel:+91${digits}`} aria-label={`Call ${name}`} className="inline-flex h-11 items-center justify-center gap-2 rounded-md border-[1.5px] border-primary-600 px-4 text-meta font-semibold text-primary-600">
              <PhoneIcon className="size-4" /> Call
            </a>
            <a
              href={`https://wa.me/91${digits}?text=${encodeURIComponent(wa)}`}
              target="_blank"
              rel="noopener noreferrer"
              aria-label={`WhatsApp ${name}`}
              className="inline-flex h-11 items-center justify-center rounded-md bg-whatsapp-600 px-4 text-meta font-semibold text-white"
            >
              WhatsApp
            </a>
          </div>
        )}
        {showLead && e.leadId && (
          <Link to={`/crm/leads/${e.leadId}`} className="flex h-11 items-center text-meta font-semibold text-primary-600">Open lead ›</Link>
        )}
      </div>
    </article>
  )
}

function SentCard({ e }: { e: Enquiry }) {
  const p = e.property
  const gone = inactive(p)
  const title = p ? formatHeadline(p) : 'Listing removed'
  return (
    <article aria-label={p?.title ?? title} className="flex flex-col overflow-hidden rounded-md border border-line-200 bg-white">
      <div className="relative aspect-video bg-line-200">
        {p?.coverImageUrl && <img src={p.coverImageUrl} alt="" loading="lazy" className="size-full object-cover" />}
        {gone && <span className="absolute inset-x-0 bottom-0 bg-ink-900/80 px-3 py-1 text-meta font-semibold text-white">No longer available</span>}
      </div>
      <div className="flex flex-col gap-1 p-4">
        {p && <p className="text-price font-bold text-ink-900">{priceOf(p)}</p>}
        <h2 className="text-body font-semibold text-ink-900">{title}</h2>
        {p && <p className="text-meta text-ink-500">{[p.locality?.name, p.city?.name].filter(Boolean).join(', ')}</p>}
        {e.createdAt && <p className="text-meta text-ink-500">You enquired <time dateTime={e.createdAt}>{formatAgo(e.createdAt)}</time></p>}
        {e.message && <Message text={e.message} lines={2} />}
        {p && !gone && (
          <Link to={propertyPath(p)} className="mt-2 inline-flex h-11 items-center justify-center rounded-md border-[1.5px] border-primary-600 text-meta font-semibold text-primary-600">View property</Link>
        )}
        {p && gone && p.city?.slug && (
          <Link
            to={`/${p.city.slug}/search${p.locality?.slug ? `?localities=${encodeURIComponent(p.locality.slug)}` : ''}`}
            className="mt-2 inline-flex h-11 items-center justify-center rounded-md border-[1.5px] border-primary-600 text-meta font-semibold text-primary-600"
          >
            See similar in {p.locality?.name ?? p.city.name}
          </Link>
        )}
      </div>
    </article>
  )
}

export function EnquiryInboxPage() {
  const { pathname } = useLocation()
  const box: Box = pathname.endsWith('/sent') ? 'sent' : 'received'
  useDocumentTitle(box === 'sent' ? 'Enquiries sent' : 'Enquiries received')
  const navigate = useNavigate()
  const { user } = useAuth()
  const broker = hasRole(user, 'BROKER')
  const verified = broker && user?.brokerProfile?.verificationStatus === 'VERIFIED'
  const q = useEnquiryInbox(box)
  const items = q.data?.pages.flatMap((p) => p.items ?? []) ?? []
  const total = q.data?.pages[0]?.totalItems

  return (
    <div className="mx-auto flex max-w-4xl flex-col gap-4 px-4 py-6">
      <h1 className="text-display font-bold text-ink-900">Enquiries</h1>
      <Tabs
        label="Enquiries"
        value={box}
        onChange={(b) => navigate(`/me/enquiries/${b}`, { replace: true })}
        options={[{ value: 'received', label: 'Received' }, { value: 'sent', label: 'Sent' }]}
      />
      {box === 'received' && verified && (
        <Link to="/crm/leads" className="rounded-md bg-primary-50 p-3 text-meta font-semibold text-primary-700">Manage these in your CRM ›</Link>
      )}
      {q.isPending ? (
        <div className="flex flex-col gap-3" aria-busy>
          {Array.from({ length: box === 'sent' ? 3 : 4 }, (_, i) => <Skeleton key={i} className="h-36 w-full" />)}
        </div>
      ) : q.isError && !q.data ? (
        <ErrorState message={errorMessage(q.error)} onRetry={() => void q.refetch()} />
      ) : items.length === 0 ? (
        box === 'received' ? (
          <EmptyState
            title="No enquiries yet"
            hint="When someone enquires about your listing, it shows up here."
            action={<Link to="/post-property" className="inline-flex h-11 items-center font-semibold text-primary-600">Post property FREE</Link>}
          />
        ) : (
          <EmptyState
            title="You haven't enquired about any property yet."
            action={<Link to={user?.preferredCity ? `/${user.preferredCity}/search` : '/'} className="inline-flex h-11 items-center font-semibold text-primary-600">Search properties</Link>}
          />
        )
      ) : (
        <>
          <p className="text-meta text-ink-500">{total} {total === 1 ? 'enquiry' : 'enquiries'}</p>
          <div className={box === 'sent' ? 'grid gap-4 md:grid-cols-2' : 'flex flex-col gap-3'}>
            {items.map((e, i) => (box === 'sent' ? <SentCard key={e.id ?? i} e={e} /> : <ReceivedCard key={e.id ?? i} e={e} showLead={verified} />))}
          </div>
          {q.isFetchNextPageError && <p role="alert" className="text-meta text-danger-600">{errorMessage(q.error)}</p>}
          {q.hasNextPage && (
            <Button variant="secondary" className="self-center" loading={q.isFetchingNextPage} onClick={() => void q.fetchNextPage()}>
              {q.isFetchNextPageError ? 'Retry' : 'Load more'}
            </Button>
          )}
        </>
      )}
    </div>
  )
}
