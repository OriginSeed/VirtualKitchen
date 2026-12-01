import { useEffect, useRef, type ReactNode } from 'react'
import './BottomSheet.css'

interface BottomSheetProps {
  /** Accessible name; also shown as the title unless `header` replaces it. */
  title: string
  /** Custom header content shown instead of the title (e.g. the signed-in user). */
  header?: ReactNode
  onClose: () => void
  children: ReactNode
  /** Actions kept in view under the scrolling body (e.g. the sheet's main button). */
  footer?: ReactNode
}

/**
 * A panel that slides up from the bottom of the screen on phones (a centred dialog on wider screens). The body
 * scrolls while the header and footer stay put; Escape, the ✕ and a tap on the backdrop close it.
 */
export default function BottomSheet({ title, header, onClose, children, footer }: BottomSheetProps) {
  const sheetRef = useRef<HTMLDivElement>(null)
  const onCloseRef = useRef(onClose)
  useEffect(() => {
    onCloseRef.current = onClose
  })

  useEffect(() => {
    const previousFocus = document.activeElement as HTMLElement | null
    sheetRef.current?.querySelector<HTMLElement>('.vk-bottom-sheet-body button, .vk-bottom-sheet-body a')?.focus()
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onCloseRef.current()
    }
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('keydown', onKey)
      previousFocus?.focus?.()
    }
  }, [])

  return (
    <div className="vk-bottom-sheet-backdrop" onClick={onClose}>
      <div
        ref={sheetRef}
        className="vk-bottom-sheet vk-sheet"
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(event) => event.stopPropagation()}
      >
        <div className="vk-bottom-sheet-handle" aria-hidden="true" />
        <div className="vk-bottom-sheet-header">
          <div className="vk-bottom-sheet-title">{header ?? <strong>{title}</strong>}</div>
          <button type="button" className="vk-bottom-sheet-close" onClick={onClose} aria-label="Close">✕</button>
        </div>
        <div className="vk-bottom-sheet-body vk-sheet-body">{children}</div>
        {footer && <div className="vk-bottom-sheet-footer">{footer}</div>}
      </div>
    </div>
  )
}
