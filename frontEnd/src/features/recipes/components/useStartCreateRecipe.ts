import { useCallback } from 'react'
import { useNavigate } from 'react-router-dom'
import type { RecipeDraft } from '../../../api'
import { draftToCreateRecipe } from '@vk/core/recipe/creator/draftToCreateRecipe'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { draftKeys, readDraft, writeDraft } from '../../../shared/drafts/draftStore'
import { EMPTY_CREATE_RECIPE_DRAFT, type CreateRecipeDraft } from './createRecipeDraft'

type Options = {
  /** Where the create dialog lives on this page (My Recipes); without it, the draft is saved and My Recipes opens it. */
  onCreateHere?: (draft: CreateRecipeDraft) => void
  /** The page's unsaved new-recipe draft, when it holds one in state (else it is read from storage). */
  currentCreateDraft?: CreateRecipeDraft
  /** Runs once the user has agreed, before the create dialog opens (e.g. to close the assistant). */
  onStart?: () => void | Promise<void>
}

const hasContent = (draft: CreateRecipeDraft | undefined) =>
  Boolean(draft && (draft.title?.trim() || draft.description?.trim() || draft.recipeText?.trim()))

/**
 * Opens the New Recipe dialog prefilled with a recipe card from the assistant, asking first when it would replace a
 * new recipe the user had started typing.
 */
export function useStartCreateRecipe({ onCreateHere, currentCreateDraft, onStart }: Options = {}) {
  const navigate = useNavigate()
  const confirm = useConfirm()

  return useCallback(async (recipeDraft: RecipeDraft) => {
    const saved = currentCreateDraft ?? readDraft<CreateRecipeDraft>(draftKeys.newRecipe())
    if (hasContent(saved)) {
      const ok = await confirm({
        eyebrow: 'New recipe',
        title: 'Replace your unsaved new recipe?',
        message: 'You started a new recipe earlier and haven’t created it yet. Replace what you typed there with this AI recipe?',
        confirmLabel: 'Replace',
        tone: 'default',
      })
      if (!ok) return
    }
    const next: CreateRecipeDraft = { ...EMPTY_CREATE_RECIPE_DRAFT, ...draftToCreateRecipe(recipeDraft), mode: 'ai' }
    await onStart?.()
    if (onCreateHere) {
      onCreateHere(next)
    } else {
      writeDraft(draftKeys.newRecipe(), next)
      navigate('/kitchen/recipes?create=1')
    }
  }, [navigate, confirm, onCreateHere, currentCreateDraft, onStart])
}
