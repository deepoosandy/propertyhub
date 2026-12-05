import { Link } from 'react-router'
import { hasRole, useAuth } from '@/features/auth'
import { errorMessage } from '@/shared/lib/errors'
import { Badge, ErrorState, ShieldIcon } from '@/shared/ui'
import { gateStatus, type GateStatus } from '../gate'
import { CRM_ERRORS } from '../labels'


const COPY: Record<GateStatus, { title: string; status?: string; body: string; cta?: string }> = {
  UNVERIFIED: {
    title: 'Get verified to use the CRM',
    status: 'Not verified',
    body: 'Complete your broker profile (agency, RERA number, cities) to request verification.',
    cta: 'Complete broker profile',
  },
  PENDING: {
    title: 'Your verification is under review',
    status: 'Under review',
    body: "We're checking your broker details.",
  },
  REJECTED: {
    title: 'Get verified to use the CRM',
    status: 'Not approved',
    body: 'Your verification was not approved. Update your broker profile and try again.',
    cta: 'Update broker profile',
  },
  NOT_AVAILABLE: {
    title: "The CRM isn't available on your account right now",
    body: 'Your enquiries are still in the inbox below.',
  },
  NOT_BROKER: {
    title: 'The CRM is for brokers',
    body: 'Brokers get a free lead pipeline, follow-up reminders and site visit planning. Register as a broker to use it.',
    cta: 'Become a broker',
  },
}

export function CrmGate({ status }: { status: GateStatus }) {
  const c = COPY[status]
  return (
    <section aria-labelledby="crm-gate-title" className="mx-auto flex max-w-md flex-col items-center gap-3 px-4 py-12 text-center">
      <ShieldIcon className="size-12 text-primary-600" />
      <h1 id="crm-gate-title" className="text-display font-bold text-ink-900">{c.title}</h1>
      {status !== 'NOT_BROKER' && status !== 'NOT_AVAILABLE' && (
        <p className="text-body text-ink-700">Verified brokers get a free lead pipeline, follow-up reminders and site visit planning.</p>
      )}
      {c.status && (
        <p className="flex items-center gap-2 text-meta text-ink-700">
          Status: <Badge>{c.status}</Badge>
        </p>
      )}
      <p className="text-body text-ink-700">{c.body}</p>
      {c.cta && (
        <Link
          to="/account#broker"
          className="inline-flex h-11 items-center rounded-md bg-gradient-to-br from-primary-600 to-primary-500 px-4 text-meta font-semibold text-white"
        >
          {c.cta}
        </Link>
      )}
      <Link to="/me/enquiries/received" className="flex h-11 items-center text-meta font-semibold text-primary-600">
        Enquiries received ›
      </Link>
    </section>
  )
}

/** Error area for CRM queries: the gate on 403, else ErrorState with CRM copy. */
export function CrmError({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const { user } = useAuth()
  const gate = gateStatus(error, hasRole(user, 'BROKER'))
  if (gate) return <CrmGate status={gate} />
  return <ErrorState message={errorMessage(error, CRM_ERRORS)} onRetry={onRetry} />
}
