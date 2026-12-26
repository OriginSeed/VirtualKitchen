import { useSyncExternalStore } from 'react'

/** Bumps when AI credits were spent or bought somewhere on the page, so every shown balance is fetched again. */
let changes = 0
const listeners = new Set<() => void>()

export const creditsChanged = () => {
  changes += 1
  listeners.forEach((listener) => listener())
}

const subscribe = (listener: () => void) => {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

export const useCreditChanges = () => useSyncExternalStore(subscribe, () => changes)
