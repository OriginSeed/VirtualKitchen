import { useState } from 'react'
import type { RecipeDraft } from '../../../api'
import AssistantDrawer, { type KitchenAssistantMode } from './AssistantDrawer'

const MODE_KEY = 'vk.kitchenAssistant.mode'

const readMode = (): KitchenAssistantMode => {
  try {
    return window.localStorage.getItem(MODE_KEY) === 'GLOBAL' ? 'GLOBAL' : 'CREATE'
  } catch {
    return 'CREATE'
  }
}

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
  const [mode, setMode] = useState<KitchenAssistantMode>(readMode)
  const changeMode = (next: KitchenAssistantMode) => {
    setMode(next)
    try {
      window.localStorage.setItem(MODE_KEY, next)
    } catch {
      // Storage unavailable: the mode just isn't remembered.
    }
  }
  return (
    <AssistantDrawer
      key={mode}
      scope={mode}
      tabs={{ active: mode, onChange: changeMode }}
      onClose={onClose}
      onOpenRecipe={onOpenRecipe}
      onStartCreate={onStartCreate}
    />
  )
}
