import { useEffect, type RefObject } from 'react'
import { useLocation } from 'react-router-dom'

/** How long the page may keep growing above the section before it is left alone. */
const SETTLE_MS = 4000

/**
 * Scrolls to the section named in the address (`#credits`), and keeps it in view while the sections above it are
 * still loading. Stops as soon as the user scrolls, taps or types.
 */
export function useScrollToSection(pageRef: RefObject<HTMLElement | null>) {
  const { hash, key } = useLocation()
  useEffect(() => {
    const page = pageRef.current
    const section = hash.length > 1 ? document.getElementById(hash.slice(1)) : null
    if (!page || !section) return undefined
    const observer = new ResizeObserver(() => section.scrollIntoView({ block: 'start' }))
    observer.observe(page)
    const stop = () => observer.disconnect()
    const timer = window.setTimeout(stop, SETTLE_MS)
    const userEvents = ['wheel', 'touchstart', 'pointerdown', 'keydown'] as const
    userEvents.forEach((name) => window.addEventListener(name, stop, { passive: true }))
    return () => {
      stop()
      window.clearTimeout(timer)
      userEvents.forEach((name) => window.removeEventListener(name, stop))
    }
  }, [hash, key, pageRef])
}
