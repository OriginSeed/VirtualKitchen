import { useEffect, useState } from 'react'

/**
 * How much of the bottom of the layout viewport the on-screen keyboard covers, in CSS pixels (0 when it is closed
 * or the browser already resizes the page for it, as Android Chrome does). iOS Safari keeps `position: fixed;
 * bottom: 0` panels under the keyboard, so a chat panel lifts its bottom edge by this much to keep its input
 * visible. Only tracked while `active`.
 */
export function useKeyboardInset(active = true): number {
  const [inset, setInset] = useState(0)

  useEffect(() => {
    const viewport = window.visualViewport
    if (!active || !viewport) return
    const update = () => {
      const covered = window.innerHeight - (viewport.height + viewport.offsetTop)
      // Ignore the few pixels browsers report while their toolbars slide.
      setInset(covered > 60 ? Math.round(covered) : 0)
    }
    update()
    viewport.addEventListener('resize', update)
    viewport.addEventListener('scroll', update)
    return () => {
      viewport.removeEventListener('resize', update)
      viewport.removeEventListener('scroll', update)
    }
  }, [active])

  return active ? inset : 0
}
