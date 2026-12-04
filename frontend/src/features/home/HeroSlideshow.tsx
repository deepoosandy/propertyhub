import { useEffect, useState } from 'react'
import houseDusk from '@/assets/hero/house-dusk.webp'
import livingRoom from '@/assets/hero/living-room.webp'
import modernVilla from '@/assets/hero/modern-villa.webp'
import openLiving from '@/assets/hero/open-living.webp'
import villaPool from '@/assets/hero/villa-pool.webp'
import whiteHouse from '@/assets/hero/white-house.webp'

// Photos: Unsplash (free licence), stored locally so the hero never depends on a third-party host.
const SLIDES = [
  { src: houseDusk, label: 'Modern house at dusk' },
  { src: villaPool, label: 'Villa with pool' },
  { src: openLiving, label: 'Open-plan living and dining' },
  { src: modernVilla, label: 'Modern villa' },
  { src: livingRoom, label: 'Bright living room' },
  { src: whiteHouse, label: 'White house with garden' },
]
const INTERVAL_MS = 5000

/**
 * Sliding background photos for the home hero. The first slide is cloned at the end so
 * the last → first step keeps sliding left; we then snap back to index 0 without animation.
 */
export function HeroSlideshow() {
  const [index, setIndex] = useState(0)
  const [animate, setAnimate] = useState(true)

  useEffect(() => {
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
    const t = setInterval(() => {
      setAnimate(true)
      setIndex((i) => i + 1)
    }, INTERVAL_MS)
    return () => clearInterval(t)
  }, [index])

  // Re-enable the transition on the frame after an un-animated snap back.
  useEffect(() => {
    if (animate) return
    const r = requestAnimationFrame(() => requestAnimationFrame(() => setAnimate(true)))
    return () => cancelAnimationFrame(r)
  }, [animate])

  const onSlideEnd = () => {
    if (index === SLIDES.length) {
      setAnimate(false)
      setIndex(0)
    }
  }

  const current = index % SLIDES.length

  return (
    <>
      <div aria-hidden className="pointer-events-none absolute inset-0 overflow-hidden">
        <div
          className={`flex h-full ${animate ? 'transition-transform duration-700 ease-in-out' : ''}`}
          style={{ transform: `translateX(-${index * 100}%)` }}
          onTransitionEnd={onSlideEnd}
        >
          {[...SLIDES, ...SLIDES.slice(0, 1)].map((s, i) => (
            <img
              key={i}
              src={s.src}
              alt=""
              loading={i === 0 ? 'eager' : 'lazy'}
              className="h-full w-full shrink-0 object-cover"
            />
          ))}
        </div>
        {/* Darken for text contrast (AA on white headline) */}
        <div className="absolute inset-0 bg-gradient-to-b from-ink-900/70 via-primary-900/55 to-ink-900/80" />
      </div>

      <div className="absolute inset-x-0 bottom-20 z-10 flex justify-center gap-2 md:bottom-28">
        {SLIDES.map((s, i) => (
          <button
            key={s.label}
            type="button"
            aria-label={`Show photo: ${s.label}`}
            aria-current={i === current}
            onClick={() => {
              setAnimate(true)
              setIndex(i)
            }}
            className={`h-2 rounded-full transition-all ${i === current ? 'w-6 bg-white' : 'w-2 bg-white/50 hover:bg-white/80'}`}
          />
        ))}
      </div>
    </>
  )
}
