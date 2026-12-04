import { useParams } from 'react-router'
import { lastCity, useCities } from '@/features/locations'

/** City for nav links: route param → last chosen → first active city from the API. */
export function useCurrentCity(): string | undefined {
  const { city } = useParams()
  const cities = useCities()
  const known = (slug: string | null | undefined) => !!slug && !!cities.data?.some((c) => c.slug === slug)
  if (known(city)) return city
  const remembered = lastCity.get()
  if (known(remembered)) return remembered ?? undefined
  return cities.data?.[0]?.slug
}
