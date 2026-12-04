import { Link } from 'react-router'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { EmptyState } from '@/shared/ui'

/** Placeholder for navigation targets whose feature slice isn't built yet. */
export function ComingSoon({ title, hint }: { title: string; hint: string }) {
  useDocumentTitle(title)
  return (
    <EmptyState
      title={`${title} — coming soon`}
      hint={hint}
      action={<Link to="/" className="text-primary-600 underline">Back to home</Link>}
    />
  )
}
