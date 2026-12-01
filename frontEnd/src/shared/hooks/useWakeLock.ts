import { useEffect } from 'react'

type WakeLockSentinelLike = { release: () => Promise<void>; addEventListener?: (type: 'release', listener: () => void) => void }
type WakeLockLike = { request: (type: 'screen') => Promise<WakeLockSentinelLike> }

/**
 * Keeps the screen on while `active` (cook mode: hands are busy, the phone shouldn't dim mid-step). Browsers drop
 * the lock when the page is hidden, so it is asked for again when the page comes back. Does nothing where the
 * Screen Wake Lock API isn't available.
 */
export function useWakeLock(active: boolean) {
  useEffect(() => {
    const wakeLock = (navigator as Navigator & { wakeLock?: WakeLockLike }).wakeLock
    if (!active || !wakeLock) return
    let sentinel: WakeLockSentinelLike | null = null
    let cancelled = false

    const acquire = async () => {
      if (document.visibilityState !== 'visible' || sentinel) return
      try {
        const next = await wakeLock.request('screen')
        if (cancelled) {
          void next.release()
          return
        }
        sentinel = next
        next.addEventListener?.('release', () => {
          if (sentinel === next) sentinel = null
        })
      } catch {
        // Refused (battery saver, no user gesture yet, …): the screen just dims as usual.
      }
    }

    void acquire()
    const onVisibility = () => void acquire()
    document.addEventListener('visibilitychange', onVisibility)
    return () => {
      cancelled = true
      document.removeEventListener('visibilitychange', onVisibility)
      void sentinel?.release().catch(() => undefined)
      sentinel = null
    }
  }, [active])
}
