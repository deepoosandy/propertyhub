import { useState } from 'react'

/** "Now" fixed at mount (render stays pure); lists refetch often enough for overdue labels. */
export function useNow(): number {
  const [now] = useState(() => Date.now())
  return now
}
