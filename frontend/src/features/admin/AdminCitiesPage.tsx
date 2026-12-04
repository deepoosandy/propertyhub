import { useState } from 'react'
import type { AdminCity } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { useDocumentTitle } from '@/shared/lib/useDocumentTitle'
import { Badge, cx, EmptyState, ErrorState, Input, Skeleton, Switch } from '@/shared/ui'
import { AdminNav } from './AdminNav'
import { useAdminCities, useAdminLocalities, useToggleCity, useToggleLocality } from './api'

function LoadingRows() {
  return (
    <div className="flex flex-col gap-2" aria-busy>
      <Skeleton className="h-16 w-full" />
      <Skeleton className="h-16 w-full" />
    </div>
  )
}

function LocalityPanel({ city }: { city: AdminCity }) {
  const localities = useAdminLocalities(city.slug)
  const toggle = useToggleLocality()
  const [filter, setFilter] = useState('')
  const [error, setError] = useState<string>()

  const q = filter.trim().toLowerCase()
  const shown = (localities.data ?? []).filter((l) => !q || l.name.toLowerCase().includes(q))

  return (
    <section aria-labelledby="localities-heading" className="flex flex-col gap-3">
      <h2 id="localities-heading" className="text-title font-semibold text-ink-900">
        Localities in {city.name}
      </h2>
      {!city.active && (
        <p role="note" className="rounded-md border border-line-200 bg-primary-50 p-3 text-meta text-ink-700">
          {city.name} is disabled, so all of its localities are hidden from the public regardless of their own setting.
        </p>
      )}
      <Input label="Filter localities" type="search" value={filter} onChange={(e) => setFilter(e.target.value)} />
      {error && (
        <p role="alert" className="text-meta text-danger-600">
          {error}
        </p>
      )}
      {localities.isPending ? (
        <LoadingRows />
      ) : localities.isError ? (
        <ErrorState message={errorMessage(localities.error)} onRetry={() => void localities.refetch()} />
      ) : shown.length === 0 ? (
        <EmptyState title={q ? 'No localities match' : 'No localities yet'} />
      ) : (
        <ul className="divide-y divide-line-200 rounded-md border border-line-200 bg-white">
          {shown.map((l) => (
            <li key={l.id} className="flex items-center justify-between gap-3 px-4 py-3">
              <span>
                <span className="block font-medium text-ink-900">{l.name}</span>
                {l.pincode && <span className="text-meta text-ink-500">{l.pincode}</span>}
              </span>
              <Switch
                checked={l.active}
                label={`${l.name} active`}
                onChange={(active) => {
                  setError(undefined)
                  toggle.mutate(
                    { citySlug: city.slug, localitySlug: l.slug, active },
                    { onError: (e) => setError(`Couldn't update ${l.name}. ${errorMessage(e)}`) },
                  )
                }}
              />
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export function AdminCitiesPage() {
  useDocumentTitle('Cities & localities')
  const cities = useAdminCities()
  const toggle = useToggleCity()
  const [selected, setSelected] = useState<string>()
  const [error, setError] = useState<string>()

  const selectedCity = cities.data?.find((c) => c.slug === selected)

  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-6 px-4 py-6">
      <AdminNav />
      <h1 className="text-display font-bold text-ink-900">Cities &amp; localities</h1>
      <div className="grid gap-6 md:grid-cols-2">
        <section aria-labelledby="cities-heading" className="flex flex-col gap-3">
          <h2 id="cities-heading" className="text-title font-semibold text-ink-900">
            Cities
          </h2>
          {error && (
            <p role="alert" className="text-meta text-danger-600">
              {error}
            </p>
          )}
          {cities.isPending ? (
            <LoadingRows />
          ) : cities.isError ? (
            <ErrorState message={errorMessage(cities.error)} onRetry={() => void cities.refetch()} />
          ) : cities.data.length === 0 ? (
            <EmptyState title="No cities yet" />
          ) : (
            <ul className="flex flex-col gap-2">
              {cities.data.map((c) => (
                <li
                  key={c.id}
                  className={cx(
                    'flex items-center justify-between gap-3 rounded-md border bg-white px-4 py-3',
                    c.slug === selected ? 'border-primary-600' : 'border-line-200',
                  )}
                >
                  <button
                    type="button"
                    aria-pressed={c.slug === selected}
                    onClick={() => setSelected(c.slug)}
                    className="flex min-h-11 flex-1 flex-col items-start text-left"
                  >
                    <span className="flex items-center gap-2 font-semibold text-ink-900">
                      {c.name}
                      <Badge tone={c.active ? 'verified' : 'neutral'}>{c.active ? 'Active' : 'Inactive'}</Badge>
                    </span>
                    <span className="text-meta text-ink-500">
                      {c.state} · {c.activeLocalityCount} of {c.localityCount} localities active
                    </span>
                  </button>
                  <Switch
                    checked={c.active}
                    label={`${c.name} active`}
                    onChange={(active) => {
                      setError(undefined)
                      toggle.mutate(
                        { citySlug: c.slug, active },
                        { onError: (e) => setError(`Couldn't update ${c.name}. ${errorMessage(e)}`) },
                      )
                    }}
                  />
                </li>
              ))}
            </ul>
          )}
        </section>
        {selectedCity ? (
          <LocalityPanel key={selectedCity.slug} city={selectedCity} />
        ) : (
          cities.data && cities.data.length > 0 && <EmptyState title="Select a city" hint="Its localities will appear here." />
        )}
      </div>
    </div>
  )
}
