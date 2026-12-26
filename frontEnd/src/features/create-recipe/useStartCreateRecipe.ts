import { useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import type { RecipeDraft } from '../../api'
import { readDraft, writeDraft } from '../../shared/drafts/draftStore'
import { CREATE_RECIPE_PATH, type CreateRecipeLocationState } from './createRecipePath'
import { EMPTY_CREATE_RECIPE_DRAFT, normalizeCreateRecipeDraft, type CreateRecipeDraft } from './model/createRecipeDraft'
import { draftFromAi } from './model/draftFromAi'
import { loadOwnCreateDraft, OWN_CREATE_DRAFT } from './ownCreateDraft'

/**
 * Opens the Create page filled in with a recipe the AI suggested somewhere else (e.g. a different dish in a recipe's
 * chat). What the form held before can be brought back there with Undo. `onStart` runs first, e.g. to save the open recipe.
 */
export function useStartCreateRecipe({ onStart }: { onStart?: () => void | Promise<void> } = {}) {
  const navigate = useNavigate()

  return useCallback(async (recipeDraft: RecipeDraft) => {
    await onStart?.()
    await loadOwnCreateDraft()
    const replacedDraft = normalizeCreateRecipeDraft(readDraft<CreateRecipeDraft>(OWN_CREATE_DRAFT))
    // A different recipe from another chat: it starts without the saved recipe and chat of the one it replaces.
    writeDraft(OWN_CREATE_DRAFT, draftFromAi(EMPTY_CREATE_RECIPE_DRAFT, recipeDraft))
    navigate(CREATE_RECIPE_PATH, { state: { replacedDraft } satisfies CreateRecipeLocationState })
  }, [navigate, onStart])
}
