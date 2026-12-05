import { useRef, useState } from 'react'
import type { MediaAsset } from '@/shared/api/types'
import { errorMessage } from '@/shared/lib/errors'
import { Button, cx } from '@/shared/ui'
import { listingApi, MEDIA_ERRORS } from './api'

export interface Photo {
  media: MediaAsset
  isCover: boolean
}

const MAX_PHOTOS = 30 // contract: items maxItems 30
const MAX_BYTES = 10 * 1024 * 1024 // contract: ≤ 10 MB
const TYPES = ['image/jpeg', 'image/png', 'image/webp'] // contract: HEIC → 415 MEDIA_UNSUPPORTED_TYPE

interface Props {
  photos: Photo[]
  onChange: (photos: Photo[]) => void
}

export function PhotosStep({ photos, onChange }: Props) {
  const input = useRef<HTMLInputElement>(null)
  const [uploading, setUploading] = useState(0)
  const [errors, setErrors] = useState<string[]>([])

  async function add(files: FileList | null) {
    if (!files?.length) return
    const room = MAX_PHOTOS - photos.length
    const picked = Array.from(files).slice(0, Math.max(room, 0))
    const problems: string[] = []
    if (files.length > room) problems.push(`Only ${MAX_PHOTOS} photos are allowed per listing.`)
    const valid = picked.filter((f) => {
      if (!TYPES.includes(f.type)) problems.push(`${f.name}: use JPG, PNG or WebP.`)
      else if (f.size > MAX_BYTES) problems.push(`${f.name}: larger than 10 MB.`)
      else return true
      return false
    })
    setUploading(valid.length)
    let next = photos
    // Sequential uploads: gentler on slow mobile networks than parallel.
    for (const file of valid) {
      try {
        const media = await listingApi.upload(file)
        next = [...next, { media, isCover: next.length === 0 }]
        onChange(next)
      } catch (e) {
        problems.push(`${file.name}: ${errorMessage(e, MEDIA_ERRORS)}`)
      } finally {
        setUploading((n) => n - 1)
      }
    }
    setErrors(problems)
    if (input.current) input.current.value = ''
  }

  const move = (i: number, d: -1 | 1) => {
    const j = i + d
    if (j < 0 || j >= photos.length) return
    const next = [...photos]
    ;[next[i], next[j]] = [next[j]!, next[i]!]
    onChange(next)
  }
  const remove = (i: number) => {
    const next = photos.filter((_, k) => k !== i)
    if (next.length && !next.some((p) => p.isCover)) next[0] = { ...next[0]!, isCover: true }
    onChange(next)
  }
  const cover = (i: number) => onChange(photos.map((p, k) => ({ ...p, isCover: k === i })))

  return (
    <div className="flex flex-col gap-4">
      <p className="text-meta text-ink-500">
        Clear, bright photos help buyers decide. Add up to {MAX_PHOTOS}; the cover photo is shown in search results.
      </p>

      <label
        className={cx(
          'flex cursor-pointer flex-col items-center gap-2 rounded-lg border-2 border-dashed border-primary-500/40 bg-primary-50/50 px-4 py-8 text-center transition hover:border-primary-600 hover:bg-primary-50',
          photos.length >= MAX_PHOTOS && 'pointer-events-none opacity-50',
        )}
        onDragOver={(e) => e.preventDefault()}
        onDrop={(e) => {
          e.preventDefault()
          void add(e.dataTransfer.files)
        }}
      >
        <span className="text-title font-semibold text-primary-600">+ Add photos</span>
        <span className="text-meta text-ink-500">Tap to choose or drag &amp; drop · JPG, PNG, WebP · max 10 MB each</span>
        <input
          ref={input}
          type="file"
          accept={TYPES.join(',')}
          multiple
          className="sr-only"
          aria-label="Add photos"
          onChange={(e) => void add(e.target.files)}
        />
      </label>

      {uploading > 0 && <p role="status" className="text-meta text-ink-500">Uploading {uploading} photo{uploading > 1 ? 's' : ''}…</p>}
      {errors.length > 0 && (
        <ul role="alert" className="list-disc pl-5 text-meta text-danger-600">
          {errors.map((e) => <li key={e}>{e}</li>)}
        </ul>
      )}

      {photos.length > 0 && (
        <ul className="grid grid-cols-2 gap-3 sm:grid-cols-3">
          {photos.map((p, i) => (
            <li key={p.media.id} className={cx('overflow-hidden rounded-md border-2 bg-white', p.isCover ? 'border-primary-600' : 'border-line-200')}>
              <div className="relative aspect-[4/3] bg-line-200">
                <img src={p.media.urls?.card ?? p.media.urls?.thumb} alt={`Photo ${i + 1}`} className="size-full object-cover" />
                {p.isCover && <span className="absolute top-1 left-1 rounded-sm bg-primary-600 px-2 py-0.5 text-caption font-semibold text-white">Cover</span>}
              </div>
              <div className="flex items-center justify-between gap-1 p-1">
                <div className="flex">
                  <button type="button" aria-label={`Move photo ${i + 1} left`} disabled={i === 0} onClick={() => move(i, -1)} className="size-9 rounded-sm text-ink-700 hover:bg-primary-50 disabled:opacity-30">←</button>
                  <button type="button" aria-label={`Move photo ${i + 1} right`} disabled={i === photos.length - 1} onClick={() => move(i, 1)} className="size-9 rounded-sm text-ink-700 hover:bg-primary-50 disabled:opacity-30">→</button>
                </div>
                {!p.isCover && <Button variant="ghost" className="h-9 px-2" onClick={() => cover(i)}>Set cover</Button>}
                <button type="button" aria-label={`Remove photo ${i + 1}`} onClick={() => remove(i)} className="size-9 rounded-sm text-danger-600 hover:bg-accent-50">✕</button>
              </div>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
