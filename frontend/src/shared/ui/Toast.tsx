import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { ToastContext, type ToastApi, type Tone } from './toastContext'
import { cx } from './cx'

interface ToastItem {
  id: number
  message: string
  tone: Tone
}
let nextId = 0

function ToastView({ item, onDone }: { item: ToastItem; onDone: (id: number) => void }) {
  useEffect(() => {
    const t = setTimeout(() => onDone(item.id), 4000)
    return () => clearTimeout(t)
  }, [item.id, onDone])
  return (
    <div
      className={cx(
        'pointer-events-auto rounded-md px-4 py-3 text-meta font-semibold text-white shadow-sheet',
        item.tone === 'error' ? 'bg-danger-600' : 'bg-ink-900',
      )}
    >
      {item.message}
    </div>
  )
}

/** Toasts (design-system §4): success / error, auto-dismiss 4 s, announced politely. */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])
  const remove = useCallback((id: number) => setItems((list) => list.filter((t) => t.id !== id)), [])
  const api = useMemo<ToastApi>(
    () => ({ show: (message, tone = 'success') => setItems((list) => [...list.slice(-2), { id: ++nextId, message, tone }]) }),
    [],
  )
  return (
    <ToastContext.Provider value={api}>
      {children}
      <div
        role="status"
        aria-live="polite"
        className="pointer-events-none fixed inset-x-4 bottom-24 z-50 flex flex-col items-center gap-2 md:bottom-6"
      >
        {items.map((t) => (
          <ToastView key={t.id} item={t} onDone={remove} />
        ))}
      </div>
    </ToastContext.Provider>
  )
}
