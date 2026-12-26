/**
 * Local crash/refresh recovery for the Recipe Tool: the latest *unsaved* session snapshot of one
 * recipe, kept in localStorage until the backend confirms a save. Never the source of truth — on
 * open, RecipeSessionContext compares it with what the backend returned and only offers it when
 * they differ.
 *
 * localStorage rather than IndexedDB: a snapshot is node/edge JSON plus image URLs (generated
 * images live on the CDN, never inline), typically tens of KB, and the synchronous API is what
 * lets `pagehide` still write it while the tab is closing. Every access tolerates a missing,
 * full, blocked or corrupt store.
 *
 * Each open page (tab) keeps its own copy, so two tabs on one recipe don't overwrite or clear each other's. A copy
 * is offered once the page that wrote it is gone (see shared/openPage.ts).
 */

import type { Process } from '../../../../types/process'

const RECOVERY_SCHEMA_VERSION = 1
const KEY_PREFIX = 'recipeTool.recovery.v1.'

export type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem' | 'key' | 'length'>

export type RecoverySnapshot = {
  schema: typeof RECOVERY_SCHEMA_VERSION
  recipeId: number
  /** Epoch ms of this write. */
  writtenAt: number
  /** The recipe's process revision the unsaved edits were based on (see backend RecipeTemplate.processRevision). */
  baseRevision: number
  /** Process ids known to exist on the backend at write time — tells "deleted by this user" apart from "created elsewhere since". */
  persistedIds: number[]
  processes: Process[]
}

/** One page's copy; without a page, the key used before copies were kept per page. */
export const recoveryKey = (recipeId: number, pageId?: string) => `${KEY_PREFIX}${recipeId}${pageId ? `.${pageId}` : ''}`

/** The keys of every copy of a recipe, with the page that wrote it (undefined: from before pages were told apart). */
const recoveryKeysOf = (storage: StorageLike, recipeId: number): { key: string; pageId?: string }[] => {
  const base = recoveryKey(recipeId)
  const found: { key: string; pageId?: string }[] = []
  for (let i = 0; i < storage.length; i++) {
    const key = storage.key(i)
    if (key === base) found.push({ key })
    else if (key?.startsWith(`${base}.`)) found.push({ key, pageId: key.slice(base.length + 1) })
  }
  return found
}

let stopped = false

/**
 * After signing out on purpose no page may put a copy back: leaving the open recipe would otherwise write its unsaved
 * steps once more, for the next person on this browser to find. `false` once someone signs in.
 */
export const stopRecoveries = (value: boolean) => {
  stopped = value
}

/** The browser's localStorage, or null when it's unavailable (private mode, blocked site data, SSR). */
export const browserStorage = (): StorageLike | null => {
  try {
    return typeof window !== 'undefined' ? window.localStorage : null
  } catch {
    return null
  }
}

export type WriteResult = { ok: true } | { ok: false; error: string }

export const writeRecovery = (storage: StorageLike | null, snapshot: Omit<RecoverySnapshot, 'schema'>, pageId?: string): WriteResult => {
  if (stopped) return { ok: true }
  if (!storage) return { ok: false, error: 'Local storage is unavailable' }
  try {
    storage.setItem(recoveryKey(snapshot.recipeId, pageId), JSON.stringify({ schema: RECOVERY_SCHEMA_VERSION, ...snapshot }))
    return { ok: true }
  } catch (error) {
    // QuotaExceededError or storage disabled — the session itself is unaffected.
    return { ok: false, error: error instanceof Error ? error.message : 'Unable to write the recovery snapshot' }
  }
}

const isProcessLike = (value: unknown): value is Process => {
  if (!value || typeof value !== 'object') return false
  const process = value as Partial<Process>
  return typeof process.id === 'number'
    && (process.type === 'MAIN' || process.type === 'SUBPROCESS')
    && typeof process.name === 'string'
    && Array.isArray(process.nodes)
    && Array.isArray(process.edges)
}

const isRecoverySnapshot = (value: unknown, recipeId: number): value is RecoverySnapshot => {
  if (!value || typeof value !== 'object') return false
  const snapshot = value as Partial<RecoverySnapshot>
  return snapshot.schema === RECOVERY_SCHEMA_VERSION
    && snapshot.recipeId === recipeId
    && typeof snapshot.writtenAt === 'number'
    && typeof snapshot.baseRevision === 'number'
    && Array.isArray(snapshot.persistedIds) && snapshot.persistedIds.every((id) => typeof id === 'number')
    && Array.isArray(snapshot.processes) && snapshot.processes.every(isProcessLike)
}

const parseSnapshot = (raw: string | null, recipeId: number): RecoverySnapshot | null => {
  try {
    const parsed: unknown = JSON.parse(raw ?? 'null')
    return isRecoverySnapshot(parsed, recipeId) ? parsed : null
  } catch {
    return null
  }
}

/**
 * This recipe's newest recovery snapshot that no other open page (`openPages`) is still working with; anything
 * unreadable (corrupt JSON, other schema, wrong shape) is removed and treated as none.
 */
export const readRecovery = (storage: StorageLike | null, recipeId: number, openPages: ReadonlySet<string> = new Set()): RecoverySnapshot | null => {
  if (!storage) return null
  try {
    let newest: RecoverySnapshot | null = null
    for (const { key, pageId } of recoveryKeysOf(storage, recipeId)) {
      if (pageId && openPages.has(pageId)) continue
      const snapshot = parseSnapshot(storage.getItem(key), recipeId)
      if (!snapshot) storage.removeItem(key)
      else if (!newest || snapshot.writtenAt > newest.writtenAt) newest = snapshot
    }
    return newest
  } catch {
    return null
  }
}

/** Removes one page's snapshot of this recipe (its changes are saved). */
export const clearOwnRecovery = (storage: StorageLike | null, recipeId: number, pageId: string) => {
  try {
    storage?.removeItem(recoveryKey(recipeId, pageId))
  } catch {
    // nothing to do — a blocked store has nothing we could clear either
  }
}

/** Removes every snapshot of this recipe except those other open pages (`openPages`) still work with. */
export const clearRecovery = (storage: StorageLike | null, recipeId: number, openPages: ReadonlySet<string> = new Set()) => {
  if (!storage) return
  try {
    recoveryKeysOf(storage, recipeId)
      .filter(({ pageId }) => !pageId || !openPages.has(pageId))
      .forEach(({ key }) => storage.removeItem(key))
  } catch {
    // nothing to do — a blocked store has nothing we could clear either
  }
}

/**
 * Removes every recipe's recovery snapshot. Used when the user signs out on purpose: a snapshot holds the full
 * steps of a (possibly private) recipe, and the next person on this browser must not find it in storage.
 */
export const clearAllRecoveries = (storage: StorageLike | null = browserStorage()) => {
  if (!storage) return
  try {
    const keys: string[] = []
    for (let i = 0; i < storage.length; i++) {
      const key = storage.key(i)
      if (key?.startsWith(KEY_PREFIX)) keys.push(key)
    }
    keys.forEach((key) => storage.removeItem(key))
  } catch {
    // best effort
  }
}

/** Drops recovery snapshots (of any recipe) older than `maxAgeMs`, and unreadable ones. */
export const pruneRecoveries = (storage: StorageLike | null, maxAgeMs: number, now: number = Date.now()) => {
  if (!storage) return
  try {
    const stale: string[] = []
    for (let i = 0; i < storage.length; i++) {
      const key = storage.key(i)
      if (!key || !key.startsWith(KEY_PREFIX)) continue
      try {
        const parsed = JSON.parse(storage.getItem(key) ?? 'null') as Partial<RecoverySnapshot> | null
        if (!parsed || typeof parsed.writtenAt !== 'number' || now - parsed.writtenAt > maxAgeMs) stale.push(key)
      } catch {
        stale.push(key)
      }
    }
    stale.forEach((key) => storage.removeItem(key))
  } catch {
    // best effort
  }
}
