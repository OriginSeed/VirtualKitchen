/**
 * Tells the open tabs of the app in this browser apart. Each page load holds a lock for as long as it is open, so what
 * another tab still has open can be told from what a closed or crashed one left behind.
 */

const LOCK_PREFIX = 'vk.page.'

/** This page load; a reload is a new one. */
export const PAGE_ID = crypto.randomUUID()

// The callback's promise never settles: the browser gives the lock back when the page goes away.
if (typeof navigator !== 'undefined' && navigator.locks) {
  navigator.locks.request(`${LOCK_PREFIX}${PAGE_ID}`, () => new Promise(() => {})).catch(() => {})
}

/** The ids of the app's other open tabs; empty when the browser can't tell. */
export async function otherOpenPages(): Promise<Set<string>> {
  try {
    const { held } = await navigator.locks.query()
    return new Set((held ?? [])
      .map((lock) => lock.name ?? '')
      .filter((name) => name.startsWith(LOCK_PREFIX) && name !== `${LOCK_PREFIX}${PAGE_ID}`)
      .map((name) => name.slice(LOCK_PREFIX.length)))
  } catch {
    return new Set()
  }
}
