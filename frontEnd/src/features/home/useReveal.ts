import { useEffect, type RefObject } from 'react'

/**
 * Adds `is-visible` to every `[data-reveal]` element under `rootRef` the first time it scrolls
 * into view. The hidden starting state lives in CSS behind `prefers-reduced-motion: no-preference`,
 * so reduced-motion users (and browsers without IntersectionObserver) see everything immediately.
 */
export function useReveal(rootRef: RefObject<HTMLElement | null>) {
  useEffect(() => {
    const root = rootRef.current
    if (!root) return
    const targets = root.querySelectorAll<HTMLElement>('[data-reveal]')

    if (typeof IntersectionObserver === 'undefined') {
      targets.forEach((target) => target.classList.add('is-visible'))
      return
    }

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (!entry.isIntersecting) continue
          entry.target.classList.add('is-visible')
          observer.unobserve(entry.target)
        }
      },
      { rootMargin: '0px 0px -40px 0px' },
    )
    targets.forEach((target) => observer.observe(target))
    return () => observer.disconnect()
  }, [rootRef])
}
