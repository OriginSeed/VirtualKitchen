import { useState } from 'react'
import KitchenAssistantDrawer from '../../assistant/components/KitchenAssistantDrawer'
import type { CreateRecipeDraft } from './createRecipeDraft'
import { useStartCreateRecipe } from './useStartCreateRecipe'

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
  /** Controlled open state, for pages that also open the drawer from elsewhere (New Recipe's "Ask AI to plan it"). */
  open?: boolean
  onOpenChange?: (open: boolean) => void
}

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
  const startCreate = useStartCreateRecipe({ onCreateHere, currentCreateDraft, onStart: () => setOpen(false) })

  return (
    <>
      <button type="button" className="vk-btn vk-btn-secondary assistant-launch" onClick={() => setOpen((o) => !o)}
        aria-pressed={open}
        title="AI assistant: plan a new recipe with AI, or ask about your recipes and the public ones">
        ✨ <span className="assistant-launch-full">AI assistant</span><span className="assistant-launch-short">AI assistant</span>
      </button>
      {open && (
        <KitchenAssistantDrawer onClose={() => setOpen(false)} onOpenRecipe={onOpenRecipe}
          onStartCreate={(recipeDraft) => void startCreate(recipeDraft)} />
      )}
    </>
  )
}
