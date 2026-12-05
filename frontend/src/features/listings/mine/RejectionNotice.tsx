import { reasonLabel } from '../rejectionReasons'

/** Poster-facing rejection reason + moderator note (PropertyDetail.rejectionReason / rejectionNote). */
export function RejectionNotice({ reason, note }: { reason?: string; note?: string }) {
  return (
    <div role="note" className="rounded-md border border-danger-600/30 bg-accent-50 p-3 text-meta">
      <p className="font-semibold text-danger-600">Not approved: {reasonLabel(reason)}</p>
      {note && <p className="mt-1 whitespace-pre-line text-ink-700">“{note}”</p>}
      <p className="mt-1 text-ink-500">Fix the details and resubmit for review.</p>
    </div>
  )
}
