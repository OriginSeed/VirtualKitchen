import { clearAllDrafts, type DraftStorage } from '../../shared/drafts/draftStore.ts'
import { browserStorage, clearAllRecoveries } from '../../features/recipe-tool/session/persistence/recoveryStore.ts'

/**
 * What a user leaves in this browser between visits: unsent forms and recovery copies of unsaved recipe steps. It is
 * kept while their session merely expired (they usually come straight back for it), and removed when they log out or
 * when someone else signs in.
 */

const OWNER_KEY = 'virtual-kitchen.work.owner'

/** Marks the kept work as `userId`'s; what somebody else left is removed first. */
export function claimLocalWork(userId: number, storage: DraftStorage | null = browserStorage()): void {
  if (!storage) return
  try {
    const owner = storage.getItem(OWNER_KEY)
    if (owner === String(userId)) return
    if (owner !== null) clearLocalWork(storage)
    storage.setItem(OWNER_KEY, String(userId))
  } catch {
    // Storage is blocked or full: nothing is kept, or it can't be told whose it is.
  }
}

/** Removes everything kept for the user who logs out. */
export function clearLocalWork(storage: DraftStorage | null = browserStorage()): void {
  clearAllDrafts(storage)
  clearAllRecoveries(storage)
  try {
    storage?.removeItem(OWNER_KEY)
  } catch {
    // Nothing kept.
  }
}
