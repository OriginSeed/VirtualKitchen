import { useState } from 'react'
import type { RecipeDraft } from '../../../api'
import AssistantDrawer, { type KitchenAssistantMode } from './AssistantDrawer'
import { openKitchenAssistantIn, readKitchenAssistantMode } from '../model/kitchenAssistantMode'

type Props = {
  onClose: () => void
  onOpenRecipe?: (recipeId: number) => void
  /** "Create this recipe" on a creator draft. */
  onStartCreate: (draft: RecipeDraft) => void
}

/**
 * The AI kitchen assistant from the recipe lists: "Create a recipe" (plan a new recipe with AI, then create it) and
 * "Ask about recipes" (the general assistant over every recipe the user can open). Each mode keeps its own chat;
 * the last mode used is remembered on this device.
 */
export default function KitchenAssistantDrawer({ onClose, onOpenRecipe, onStartCreate }: Props) {
  const [mode, setMode] = useState<KitchenAssistantMode>(readKitchenAssistantMode)
  const changeMode = (next: KitchenAssistantMode) => {
    setMode(next)
    openKitchenAssistantIn(next)
  }
  // No `key` per mode: the drawer stays mounted (no slide-in replay) and switches to the other mode's chat itself.
  return (
    <AssistantDrawer
      scope={mode}
      tabs={{ active: mode, onChange: changeMode }}
      onClose={onClose}
      onOpenRecipe={onOpenRecipe}
      onStartCreate={onStartCreate}
    />
  )
}
