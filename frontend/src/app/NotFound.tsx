import { Link } from 'react-router'
import { EmptyState } from '@/shared/ui'

export function NotFound() {
  return <EmptyState title="Page not found" action={<Link to="/" className="text-primary-600 underline">Go home</Link>} />
}
