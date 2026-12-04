import { useState } from 'react'
import type { PropertyDetail } from '@/shared/api/types'

type Image = NonNullable<PropertyDetail['images']>[number]

/** Swipeable (scroll-snap) gallery; no JS carousel library. */
export function Gallery({ images, title }: { images: Image[]; title: string }) {
  const [index, setIndex] = useState(0)

  if (images.length === 0) {
    return <div className="flex aspect-[4/3] items-center justify-center bg-line-200 text-meta text-ink-500">No photos yet</div>
  }

  return (
    <div className="relative">
      <div
        className="flex aspect-[4/3] snap-x snap-mandatory overflow-x-auto bg-ink-900 [scrollbar-width:none] md:rounded-md"
        onScroll={(e) => {
          const el = e.currentTarget
          setIndex(Math.round(el.scrollLeft / el.clientWidth))
        }}
        aria-label={`Photos of ${title}`}
        tabIndex={0}
      >
        {images.map((img, i) => (
          <img
            key={img.id ?? i}
            src={img.urls?.large ?? img.urls?.card}
            alt={img.caption ?? `${title} — photo ${i + 1}`}
            loading={i === 0 ? 'eager' : 'lazy'}
            decoding="async"
            className="size-full shrink-0 snap-center object-contain"
          />
        ))}
      </div>
      <span className="absolute right-2 bottom-2 rounded-full bg-ink-900/70 px-2 py-0.5 text-caption text-white">
        {Math.min(index + 1, images.length)}/{images.length}
      </span>
    </div>
  )
}
