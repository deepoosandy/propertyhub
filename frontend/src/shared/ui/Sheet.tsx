import { useEffect, useRef, type ReactNode } from 'react'
import { cx } from './cx'

interface SheetProps {
  open: boolean
  title: string
  onClose: () => void
  children: ReactNode
  footer?: ReactNode
  /** `side` = left panel on desktop (filters); default = centered modal on desktop. */
  desktop?: 'modal' | 'side'
}

/** Bottom sheet on mobile; modal or side panel from `md`. Uses native <dialog> for focus trap + Esc. */
export function Sheet({ open, title, onClose, children, footer, desktop = 'modal' }: SheetProps) {
  const ref = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    const dialog = ref.current
    if (!dialog) return
    if (open && !dialog.open) dialog.showModal?.()
    if (!open && dialog.open) dialog.close?.()
  }, [open])

  return (
    <dialog
      ref={ref}
      aria-label={title}
      onCancel={(e) => {
        e.preventDefault()
        onClose()
      }}
      onClick={(e) => e.target === ref.current && onClose()}
      className={cx(
        'm-0 mt-auto max-h-[90dvh] w-full max-w-none rounded-t-lg bg-white p-0 shadow-sheet backdrop:bg-ink-900/40',
        desktop === 'side'
          ? 'md:mr-auto md:mt-0 md:h-dvh md:max-h-dvh md:w-96 md:rounded-none'
          : 'md:m-auto md:w-[480px] md:rounded-lg',
      )}
    >
      {open && (
        <div className="flex max-h-[inherit] flex-col">
          <header className="flex items-center justify-between border-b border-line-200 px-4 py-3">
            <h2 className="text-title font-semibold text-ink-900">{title}</h2>
            <button type="button" onClick={onClose} aria-label="Close" className="size-11 text-ink-500">
              ✕
            </button>
          </header>
          <div className="flex-1 overflow-y-auto p-4">{children}</div>
          {footer && <footer className="border-t border-line-200 p-4 pb-[max(1rem,env(safe-area-inset-bottom))]">{footer}</footer>}
        </div>
      )}
    </dialog>
  )
}
