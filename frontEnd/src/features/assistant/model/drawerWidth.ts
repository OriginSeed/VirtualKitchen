/**
 * The assistant panel's width: dragging its left edge widens it, down to the default width at most. Remembered on
 * this device. Phones always use the full screen.
 */

/** The default (and narrowest) width; matches `.assistant-drawer` in assistant.css. */
export const DRAWER_MIN_WIDTH = 440
/** The widest it gets, however big the window. */
export const DRAWER_MAX_WIDTH = 1100
/** Room always left for the page beside the panel. */
export const DRAWER_PAGE_GAP = 80
/** At or below this window width the panel is full screen and can't be resized (assistant.css phone rule). */
export const DRAWER_PHONE_BREAKPOINT = 640
/** One arrow-key press on the resize handle. */
export const DRAWER_KEY_STEP = 40

const STORAGE_KEY = 'vk.assistant.width'

/** The width to use for `requested` in a window `viewportWidth` wide. */
export function clampDrawerWidth(requested: number, viewportWidth: number): number {
  const max = Math.max(DRAWER_MIN_WIDTH, Math.min(DRAWER_MAX_WIDTH, viewportWidth - DRAWER_PAGE_GAP))
  if (!Number.isFinite(requested)) return DRAWER_MIN_WIDTH
  return Math.round(Math.min(max, Math.max(DRAWER_MIN_WIDTH, requested)))
}

/** The panel's width while its left edge is dragged to `pointerX` (the panel is on the right). */
export const widthForPointer = (pointerX: number, viewportWidth: number) =>
  clampDrawerWidth(viewportWidth - pointerX, viewportWidth)

export function readDrawerWidth(): number {
  try {
    const saved = Number(window.localStorage.getItem(STORAGE_KEY))
    return saved > 0 ? saved : DRAWER_MIN_WIDTH
  } catch {
    return DRAWER_MIN_WIDTH
  }
}

export function saveDrawerWidth(width: number) {
  try {
    if (width <= DRAWER_MIN_WIDTH) window.localStorage.removeItem(STORAGE_KEY)
    else window.localStorage.setItem(STORAGE_KEY, String(width))
  } catch {
    // Storage unavailable: the width just isn't remembered.
  }
}
