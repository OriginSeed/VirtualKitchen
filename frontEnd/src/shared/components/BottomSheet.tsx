import { useEffect, useRef, type ReactNode } from 'react'
import { isTouchScreen } from '../hooks/useViewport'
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

const TEXT_FIELD = 'input:not([type="checkbox"]):not([type="radio"]):not([type="file"]), textarea'

/** Puts the focus in the first text field, so typing works at once; on a touch screen on the first button instead. */
function focusFirst(body: HTMLElement | null) {
  const field = isTouchScreen() ? null : body?.querySelector<HTMLElement>(TEXT_FIELD)
  ;(field ?? body?.querySelector<HTMLElement>('button, a'))?.focus()
}

/**
 * A panel that slides up from the bottom of the screen on phones (a centred dialog on wider screens). The body
 * scrolls while the header and footer stay put; Escape, the ✕ and a tap on the backdrop close it.
 */
export default function BottomSheet({ title, header, onClose, children, footer }: BottomSheetProps) {
  const bodyRef = useRef<HTMLDivElement>(null)
  const onCloseRef = useRef(onClose)
  useEffect(() => {
    onCloseRef.current = onClose
  })

  useEffect(() => {
    const previousFocus = document.activeElement as HTMLElement | null
    focusFirst(bodyRef.current)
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
        <div ref={bodyRef} className="vk-bottom-sheet-body vk-sheet-body">{children}</div>
        {footer && <div className="vk-bottom-sheet-footer">{footer}</div>}
      </div>
    </div>
  )
}
