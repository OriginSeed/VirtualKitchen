import { useSyncExternalStore } from 'react'
import { allowTimerSound } from './cookTimerSound'
import { CookTimerStore } from './cookTimerStore'

const tabStorage = () => {
  try {
    return window.sessionStorage
  } catch {
    return null // Site data is blocked.
  }
}

export const cookTimerStore = new CookTimerStore({ storage: tabStorage() })

const start = (timer: { stepId: string; label: string; durationMs: number }) => {
  allowTimerSound()
  cookTimerStore.start(timer)
}

/** Cook mode's step timers and the current second. They ring through `CookTimerAlerts`, also once Cook mode is closed. */
export function useCookTimers() {
  const { timers, now } = useSyncExternalStore(cookTimerStore.subscribe, cookTimerStore.getState)
  return { timers, now, start, pause: cookTimerStore.pause, resume: cookTimerStore.resume, clear: cookTimerStore.clear }
}
