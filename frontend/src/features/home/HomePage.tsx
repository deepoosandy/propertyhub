import { useEffect, useState, type ComponentType, type SVGProps } from 'react'
import { Link, useNavigate } from 'react-router'
import { lastCity, useCities, useLocalities } from '@/features/locations'
import type { PropertyType } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { CATEGORIES, CATEGORY_LABEL, categoryQuery, type SearchCategory } from '@/shared/lib/searchCategories'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import {
  ArrowRightIcon,
  BriefcaseIcon,
  BuildingIcon,
  Button,
  EmptyState,
  ErrorState,
  HouseIcon,
  LandIcon,
  MapPinIcon,
  SearchIcon,
  ShopIcon,
  Skeleton,
  Tabs,
} from '@/shared/ui'
import flatsPhoto from '@/assets/types/flats.webp'
import housesPhoto from '@/assets/types/houses.webp'
import officesPhoto from '@/assets/types/offices.webp'
import plotsPhoto from '@/assets/types/plots.webp'
import shopsPhoto from '@/assets/types/shops.webp'
import { HeroSlideshow } from './HeroSlideshow'

type Icon = ComponentType<SVGProps<SVGSVGElement>>

const BROWSE_TYPES: Array<{ type: PropertyType; label: string; icon: Icon; photo: string }> = [
  { type: 'APARTMENT', label: 'Flats', icon: BuildingIcon, photo: flatsPhoto },
  { type: 'INDEPENDENT_HOUSE', label: 'Houses', icon: HouseIcon, photo: housesPhoto },
  { type: 'PLOT', label: 'Plots', icon: LandIcon, photo: plotsPhoto },
  { type: 'SHOP', label: 'Shops', icon: ShopIcon, photo: shopsPhoto },
  { type: 'OFFICE', label: 'Offices', icon: BriefcaseIcon, photo: officesPhoto },
]

function useDebounced<T>(value: T, ms = 300): T {
  const [v, setV] = useState(value)
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms)
    return () => clearTimeout(t)
  }, [value, ms])
  return v
}

export function HomePage() {
  useDocumentTitle('Buy, rent and sell property')
  const navigate = useNavigate()
  const cities = useCities()
  const [picked, setPicked] = useState<string | null>(null)
  const [category, setCategory] = useState<SearchCategory>('BUY')
  const [text, setText] = useState('')
  const [localitySlug, setLocalitySlug] = useState<string | null>(null)
  const debounced = useDebounced(text.trim())

  const remembered = lastCity.get()
  const city =
    picked ?? (cities.data?.some((c) => c.slug === remembered) ? remembered : cities.data?.[0]?.slug) ?? undefined
  const cityName = cities.data?.find((c) => c.slug === city)?.name
  const popular = useLocalities(city)
  const suggestions = useLocalities(debounced && !localitySlug ? city : undefined, debounced)

  const go = (extra: Record<string, string> = {}) => {
    if (!city) return
    const params = categoryQuery(category)
    for (const [k, v] of Object.entries(extra)) params.set(k, v)
    if (localitySlug) params.set('localities', localitySlug)
    else if (text.trim()) params.set('q', text.trim())
    navigate(`/${city}/search?${params}`)
  }

  if (cities.isError) return <ErrorState message={errorMessage(cities.error)} onRetry={() => void cities.refetch()} />
  if (cities.data?.length === 0) return <EmptyState title="We're not live here yet" hint="Check back soon." />

  return (
    <div>
      {/* Hero */}
      <section className="relative overflow-hidden bg-primary-900 px-4 pt-20 pb-32 text-white md:pt-32 md:pb-44">
        <HeroSlideshow />
        <div className="relative mx-auto max-w-3xl text-center drop-shadow-md">
          <h1 className="text-display font-bold tracking-tight md:text-5xl md:leading-tight">
            Find your next home in {cityName ?? 'your city'}
          </h1>
          <p className="mt-3 text-body text-white/85 md:text-lg">
            Listings from owners and brokers, moderated before they go live. Contact them directly.
          </p>
        </div>
      </section>

      {/* Search card overlapping the hero */}
      <div className="relative z-10 mx-auto -mt-16 max-w-4xl px-4 md:-mt-20">
        <div className="rounded-lg bg-white p-4 shadow-xl ring-1 ring-ink-900/5 md:p-6">
          <Tabs
            label="What are you looking for"
            value={category}
            options={CATEGORIES.map((c) => ({ value: c, label: CATEGORY_LABEL[c] }))}
            onChange={setCategory}
          />
          <form
            role="search"
            className="mt-4 flex flex-col gap-3 md:flex-row md:items-stretch"
            onSubmit={(e) => {
              e.preventDefault()
              go()
            }}
          >
            {cities.isPending ? (
              <Skeleton className="h-13 md:w-48" />
            ) : (
              <div className="relative md:w-48">
                <label htmlFor="home-city" className="sr-only">City</label>
                <MapPinIcon className="pointer-events-none absolute top-1/2 left-3 size-5 -translate-y-1/2 text-primary-600" />
                <select
                  id="home-city"
                  className="h-13 w-full appearance-none rounded-md border border-line-200 bg-surface-50 pr-8 pl-10 text-body font-medium text-ink-900"
                  value={city}
                  onChange={(e) => {
                    setPicked(e.target.value)
                    setText('')
                    setLocalitySlug(null)
                  }}
                >
                  {cities.data?.map((c) => (
                    <option key={c.slug} value={c.slug}>{c.name}</option>
                  ))}
                </select>
                <span aria-hidden className="pointer-events-none absolute top-1/2 right-3 -translate-y-1/2 text-ink-500">▾</span>
              </div>
            )}
            <div className="relative flex-1">
              <label htmlFor="home-q" className="sr-only">Search locality</label>
              <SearchIcon className="pointer-events-none absolute top-1/2 left-3 size-5 -translate-y-1/2 text-ink-500" />
              <input
                id="home-q"
                type="search"
                autoComplete="off"
                placeholder={popular.data?.[0]?.name ? `Search locality, e.g. ${popular.data[0].name}` : 'Search locality'}
                className="h-13 w-full rounded-md border border-line-200 bg-surface-50 pr-4 pl-10 text-body"
                value={text}
                onChange={(e) => {
                  setText(e.target.value)
                  setLocalitySlug(null)
                }}
                role="combobox"
                aria-expanded={!!suggestions.data?.length}
                aria-controls="home-q-list"
              />
              {!localitySlug && !!suggestions.data?.length && (
                <ul
                  id="home-q-list"
                  role="listbox"
                  className="absolute inset-x-0 top-full z-20 mt-1 max-h-64 overflow-y-auto rounded-md bg-white py-1 shadow-xl ring-1 ring-ink-900/5"
                >
                  {suggestions.data.slice(0, 8).map((l) => (
                    <li key={l.slug} role="option" aria-selected={false}>
                      <button
                        type="button"
                        className="flex min-h-11 w-full items-center gap-2 px-4 text-left hover:bg-primary-50"
                        onClick={() => {
                          setText(l.name ?? '')
                          setLocalitySlug(l.slug ?? null)
                        }}
                      >
                        <MapPinIcon className="size-4 text-ink-500" />
                        {l.name}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
            <Button type="submit" size="lg" disabled={!city} className="md:px-8">
              Search
            </Button>
          </form>
        </div>
      </div>

      <div className="mx-auto flex max-w-7xl flex-col gap-12 px-4 py-12 lg:px-6">
        {/* Browse by type */}
        <section className="flex flex-col gap-4">
          <h2 className="text-title font-bold text-ink-900 md:text-display">Browse by property type</h2>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
            {BROWSE_TYPES.map(({ type, label, icon: Icon, photo }) => (
              <button
                key={type}
                type="button"
                onClick={() => go({ propertyTypes: type })}
                className="group relative aspect-[4/3] overflow-hidden rounded-lg text-left text-white shadow-sm transition hover:-translate-y-0.5 hover:shadow-lg focus-visible:ring-2 focus-visible:ring-primary-600 focus-visible:ring-offset-2"
              >
                <img
                  src={photo}
                  alt=""
                  loading="lazy"
                  className="absolute inset-0 size-full object-cover transition duration-500 group-hover:scale-105"
                />
                <span aria-hidden className="absolute inset-0 bg-gradient-to-t from-ink-900/85 via-ink-900/25 to-transparent" />
                <span className="absolute inset-x-0 bottom-0 flex items-center gap-2 p-3">
                  <span className="flex size-8 items-center justify-center rounded-full bg-white/20 backdrop-blur-sm">
                    <Icon className="size-4" />
                  </span>
                  <span className="text-body font-semibold">{label}</span>
                </span>
              </button>
            ))}
          </div>
        </section>

        {/* Popular localities */}
        {!!popular.data?.length && (
          <section className="flex flex-col gap-4">
            <div className="flex items-end justify-between gap-4">
              <h2 className="text-title font-bold text-ink-900 md:text-display">Popular localities in {cityName}</h2>
              <Link to={`/${city}/search?${categoryQuery(category)}`} className="hidden shrink-0 items-center gap-1 text-meta font-semibold text-primary-600 sm:inline-flex">
                View all <ArrowRightIcon className="size-4" />
              </Link>
            </div>
            <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
              {popular.data.slice(0, 8).map((l) => (
                <Link
                  key={l.slug}
                  to={`/${city}/search?${categoryQuery(category)}&localities=${l.slug}`}
                  className="group flex items-center gap-3 rounded-lg border border-line-200 bg-white p-3 transition hover:border-primary-600 hover:shadow-md"
                >
                  <span className="flex size-10 shrink-0 items-center justify-center rounded-md bg-surface-50 text-primary-600">
                    <MapPinIcon className="size-5" />
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-meta font-semibold text-ink-900">{l.name}</span>
                    {l.pincode && <span className="block text-caption text-ink-500">{l.pincode}</span>}
                  </span>
                  <ArrowRightIcon className="size-4 shrink-0 text-ink-500 transition group-hover:translate-x-0.5 group-hover:text-primary-600" />
                </Link>
              ))}
            </div>
          </section>
        )}

        {/* Post property CTA */}
        <section className="flex flex-col items-start gap-4 rounded-lg bg-ink-900 p-6 text-white md:flex-row md:items-center md:justify-between md:p-8">
          <div>
            <h2 className="text-title font-bold md:text-display">Own a property in {cityName ?? 'your city'}?</h2>
            <p className="mt-1 text-meta text-white/75">List it for free and get enquiries from genuine buyers and tenants.</p>
          </div>
          <Link
            to="/post-property"
            className="inline-flex h-12 shrink-0 items-center gap-2 rounded-md bg-white px-6 text-meta font-semibold text-ink-900 hover:bg-primary-50"
          >
            Post property free <ArrowRightIcon className="size-4" />
          </Link>
        </section>
      </div>
    </div>
  )
}
