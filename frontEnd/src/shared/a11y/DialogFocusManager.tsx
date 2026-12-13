import { useEffect } from 'react'

/**
 * Keyboard focus for every modal dialog in the app (anything rendered with `aria-modal="true"`), so each dialog
 * doesn't need its own trap (WCAG 2.4.3 / 2.4.11):
 *
 * - Tab and Shift+Tab cycle inside the topmost open dialog instead of reaching the page behind it.
 * - A dialog that opens without moving focus into itself gets focus on its first control.
 * - When a dialog closes and focus would otherwise fall back to the page body, focus returns to the control
 *   that opened it (or into the dialog underneath, if one is still open).
 *
 * Only Tab is trapped: popovers and menus that a dialog renders in a portal outside itself still take focus
 * when clicked. Dialogs with their own trap (BottomSheet, the slideshow) keep working, since a Tab they already
 * handled (`defaultPrevented`) is left alone. Render once, near the root.
 */
export default function DialogFocusManager() {
  useEffect(() => {
    const openers = new Map<HTMLElement, HTMLElement | null>()
    let current: HTMLElement | null = document.activeElement instanceof HTMLElement ? document.activeElement : null
    let previous: HTMLElement | null = null

    const onFocusIn = (event: FocusEvent) => {
      if (!(event.target instanceof HTMLElement) || event.target === current) return
      previous = current
      current = event.target
    }

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Tab' || event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return
      const dialog = topmost(openDialogs())
      if (!dialog) return
      const items = focusables(dialog)
      const active = document.activeElement
      if (items.length === 0) {
        event.preventDefault()
        focusContainer(dialog)
        return
      }
      const first = items[0]
      const last = items[items.length - 1]
      if (!(active instanceof Node) || !dialog.contains(active)) {
        event.preventDefault()
        ;(event.shiftKey ? last : first).focus()
      } else if (!event.shiftKey && active === last) {
        event.preventDefault()
        first.focus()
      } else if (event.shiftKey && (active === first || active === dialog)) {
        event.preventDefault()
        last.focus()
      }
    }

    const sync = () => {
      const open = openDialogs()
      for (const dialog of open) {
        if (openers.has(dialog)) continue
        const opener = current && !dialog.contains(current) ? current : previous && !dialog.contains(previous) ? previous : null
        openers.set(dialog, opener)
        // Let the dialog's own autoFocus run first; only step in if focus is still outside.
        requestAnimationFrame(() => {
          if (!dialog.isConnected || dialog.contains(document.activeElement)) return
          const [first] = focusables(dialog)
          if (first) first.focus()
          else focusContainer(dialog)
        })
      }
      for (const [dialog, opener] of [...openers]) {
        if (open.includes(dialog)) continue
        openers.delete(dialog)
        requestAnimationFrame(() => restoreFocus(dialog, opener))
      }
    }

    const observer = new MutationObserver(sync)
    observer.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['aria-modal', 'hidden', 'open'] })
    document.addEventListener('focusin', onFocusIn, true)
    document.addEventListener('keydown', onKeyDown)
    sync()
    return () => {
      observer.disconnect()
      document.removeEventListener('focusin', onFocusIn, true)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [])
  return null
}

const FOCUSABLE = [
  'a[href]', 'area[href]', 'button:not([disabled])', 'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])', 'textarea:not([disabled])', 'iframe', '[contenteditable="true"]',
  '[tabindex]:not([tabindex="-1"])',
].join(',')

const isShown = (el: Element) => el.getClientRects().length > 0 && getComputedStyle(el).visibility !== 'hidden'

const openDialogs = () => [...document.querySelectorAll<HTMLElement>('[aria-modal="true"]')].filter(isShown)

/** Portals are appended last, and a nested dialog comes after its parent: the last open one is on top. */
const topmost = (dialogs: HTMLElement[]) => dialogs[dialogs.length - 1] ?? null

const focusables = (root: HTMLElement) =>
  [...root.querySelectorAll<HTMLElement>(FOCUSABLE)].filter((el) => el.tabIndex >= 0 && isShown(el) && !el.closest('[inert]'))

function focusContainer(dialog: HTMLElement) {
  if (!dialog.hasAttribute('tabindex')) dialog.setAttribute('tabindex', '-1')
  dialog.focus()
}

/** Only when the app hasn't already put focus somewhere sensible (React drops it on the body when the dialog unmounts). */
function restoreFocus(dialog: HTMLElement, opener: HTMLElement | null) {
  const active = document.activeElement
  const lost = !active || active === document.body || !active.isConnected || dialog.contains(active)
  if (!lost) return
  if (opener && opener.isConnected && isShown(opener)) {
    opener.focus()
    return
  }
  const below = topmost(openDialogs())
  if (below) {
    const [first] = focusables(below)
    if (first) first.focus()
    else focusContainer(below)
  }
}
