import { useEffect, useRef } from 'react'

/** Coming back within this time of the last look asks for nothing. */
const MIN_INTERVAL_MS = 15_000

/**
 * Runs `look` when the user comes back to this tab (or phone) after a while: what is on screen may have been changed in
 * another tab or on another device meanwhile. The time since the page opened counts as a look too.
 * Two windows side by side both stay visible, so clicking into this one counts as coming back as well.
 */
export function useOnReturn(look: () => void, enabled = true) {
  const latest = useRef(look)
  useEffect(() => { latest.current = look })

  useEffect(() => {
    if (!enabled) return undefined
    let lastLook = Date.now()
    const onReturn = () => {
      if (document.visibilityState !== 'visible' || Date.now() - lastLook < MIN_INTERVAL_MS) return
      lastLook = Date.now()
      latest.current()
    }
    document.addEventListener('visibilitychange', onReturn)
    window.addEventListener('focus', onReturn)
    return () => {
      document.removeEventListener('visibilitychange', onReturn)
      window.removeEventListener('focus', onReturn)
    }
  }, [enabled])
}
