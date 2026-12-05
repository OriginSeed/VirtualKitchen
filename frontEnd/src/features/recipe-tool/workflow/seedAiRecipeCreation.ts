import { draftKeys, writeDraft } from '../../../shared/drafts/draftStore'
import type { RunModels } from './model/workflowSelection'

/** What the user chose in the New Recipe dialog besides the recipe flow, which is always generated. */
export type AiRecipeExtras = { VISUALS: boolean; NARRATION: boolean }

/** The recipe text AI reads: the name and description first (so they steer the flow), then the user's description. */
export function aiRecipeText({ title, description, recipeText }: { title: string; description: string; recipeText: string }) {
  const head = [title.trim() && `Recipe: ${title.trim()}`, description.trim()].filter(Boolean).join('\n')
  const text = recipeText.trim()
  return head && text ? `${head}\n\n${text}` : text
}

/**
 * Prefills AI Recipe Creation for a just-created recipe and asks it to start straight away (`autoStart`): the recipe
 * flow is always generated, plus the visuals and narration the user ticked, at the quality they picked. Uses the
 * dialog's own draft, which it clears once the generated process has been loaded. Visuals and narration still only
 * run after the user reviews and approves the generated flow.
 */
export function seedAiRecipeCreation(recipeId: number, recipeText: string, extras: AiRecipeExtras, runModels: RunModels = {}) {
  const text = recipeText.trim()
  if (!text) return
  writeDraft(draftKeys.aiRecipeCreation(recipeId), {
    selection: { PROCESS: true, VISUALS: extras.VISUALS, NARRATION: extras.NARRATION },
    recipeText: text,
    runModels,
    autoStart: true,
  })
}
