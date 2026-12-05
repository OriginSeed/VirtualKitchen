import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import type { RecipeDraft } from '../../../api'
import { draftToCreateRecipe } from '@vk/core/recipe/creator/draftToCreateRecipe'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { draftKeys, readDraft, writeDraft } from '../../../shared/drafts/draftStore'
import KitchenAssistantDrawer from '../../assistant/components/KitchenAssistantDrawer'
import { EMPTY_CREATE_RECIPE_DRAFT, type CreateRecipeDraft } from './createRecipeDraft'

type Props = {
  /** Opens a recipe the assistant links. */
  onOpenRecipe: (recipeId: number) => void
  /**
   * Where the create dialog lives on this page (My Recipes): gets the prefilled draft and opens the dialog. Without
   * it, "Create this recipe" saves the draft and goes to My Recipes with the dialog open.
   */
  onCreateHere?: (draft: CreateRecipeDraft) => void
  /** The page's unsaved new-recipe draft, when it holds one in state (else it is read from storage). */
  currentCreateDraft?: CreateRecipeDraft
  /** Controlled open state, for pages that also open the drawer from elsewhere (New Recipe's "Prefer to chat?"). */
  open?: boolean
  onOpenChange?: (open: boolean) => void
}

const hasContent = (draft: CreateRecipeDraft | undefined) =>
  Boolean(draft && (draft.title?.trim() || draft.description?.trim() || draft.recipeText?.trim()))

/**
 * "✨ AI Kitchen Assistant": the page-header button that opens the assistant (plan a new recipe with AI, or ask
 * about recipes). "Create this recipe" on a draft opens the New Recipe dialog prefilled for AI creation.
 */
export default function KitchenAssistantButton({
  onOpenRecipe, onCreateHere, currentCreateDraft, open: controlledOpen, onOpenChange,
}: Props) {
  const [uncontrolledOpen, setUncontrolledOpen] = useState(false)
  const open = controlledOpen ?? uncontrolledOpen
  const setOpen = (next: boolean | ((current: boolean) => boolean)) => {
    const value = typeof next === 'function' ? next(open) : next
    if (onOpenChange) onOpenChange(value)
    else setUncontrolledOpen(value)
  }
  const navigate = useNavigate()
  const confirm = useConfirm()

  const startCreate = async (recipeDraft: RecipeDraft) => {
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
    setOpen(false)
    if (onCreateHere) {
      onCreateHere(next)
    } else {
      writeDraft(draftKeys.newRecipe(), next)
      navigate('/kitchen/recipes?create=1')
    }
  }

  return (
    <>
      <button type="button" className="vk-btn vk-btn-secondary assistant-launch" onClick={() => setOpen((o) => !o)}
        aria-pressed={open}
        title="AI kitchen assistant: plan a new recipe with AI, or ask about your recipes and the public ones">
        ✨ <span className="assistant-launch-full">AI Kitchen Assistant</span><span className="assistant-launch-short">AI</span>
      </button>
      {open && (
        <KitchenAssistantDrawer onClose={() => setOpen(false)} onOpenRecipe={onOpenRecipe}
          onStartCreate={(recipeDraft) => void startCreate(recipeDraft)} />
      )}
    </>
  )
}
