import type { RunModels } from '../../recipe-tool/workflow/model/workflowSelection'

/**
 * How a new recipe starts: AI generates the flow from a description (the editor is there afterwards for manual
 * changes), or it is created from a recipe file someone exported.
 */
export type CreateRecipeMode = 'ai' | 'import'

/** What AI creates besides the recipe flow, which it always generates. */
export type CreateRecipeExtras = { VISUALS: boolean; NARRATION: boolean }

/** What the create-recipe dialog keeps as a draft until the recipe is created. */
export type CreateRecipeDraft = {
  title: string
  description: string
  mode: CreateRecipeMode
  /** The dish described for AI Recipe Creation (only used in "ai" mode). */
  recipeText: string
  /** Step visuals and narration to create once the generated flow is approved. */
  extras: CreateRecipeExtras
  /** AI quality per capability for this run; '' or missing keeps the account setting. */
  quality: RunModels
}

export const EMPTY_CREATE_RECIPE_DRAFT: CreateRecipeDraft = {
  title: '', description: '', mode: 'ai', recipeText: '', extras: { VISUALS: true, NARRATION: true }, quality: {},
}

/** A saved (possibly older) draft made whole: "Start from scratch" no longer exists, so it becomes AI. */
export function normalizeCreateRecipeDraft(saved: Partial<CreateRecipeDraft> | { mode?: string } | null | undefined): CreateRecipeDraft {
  const draft = { ...EMPTY_CREATE_RECIPE_DRAFT, ...(saved as Partial<CreateRecipeDraft> | undefined) }
  return {
    ...draft,
    mode: draft.mode === 'import' ? 'import' : 'ai',
    extras: { ...EMPTY_CREATE_RECIPE_DRAFT.extras, ...draft.extras },
    quality: { ...draft.quality },
  }
}
