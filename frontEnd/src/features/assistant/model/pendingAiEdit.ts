/**
 * Hands an AI edit from the recipe assistant to the editor of another recipe version: the assistant creates the new
 * version, leaves the instruction here and navigates there; that version's Recipe Tool takes it once when it opens.
 * Kept in memory only: a reload in between simply drops it (the version still exists and nothing was changed).
 */

export interface PendingAiEdit {
  instruction: string
  /** The assistant thread and message the suggestions came from, to record that they were applied. */
  source: { recipeId: number; messageId: string; suggestionIds: string[] }
}

const pending = new Map<number, PendingAiEdit>()

export function leavePendingAiEdit(recipeId: number, edit: PendingAiEdit) {
  pending.set(recipeId, edit)
}

/** The edit waiting for `recipeId`, left in place (safe in a state initializer, which StrictMode runs twice). */
export function peekPendingAiEdit(recipeId: number): PendingAiEdit | null {
  return pending.get(recipeId) ?? null
}

export function clearPendingAiEdit(recipeId: number) {
  pending.delete(recipeId)
}

/** The edit waiting for `recipeId`, removed as it is read. */
export function takePendingAiEdit(recipeId: number): PendingAiEdit | null {
  const edit = pending.get(recipeId) ?? null
  pending.delete(recipeId)
  return edit
}
