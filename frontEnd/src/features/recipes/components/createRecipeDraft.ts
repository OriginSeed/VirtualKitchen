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

/** A field the create dialog can't do without, in the order the form shows them. */
export type CreateRecipeField = 'title' | 'recipeText' | 'file'

/** What is missing from the form: `label` names it in the summary, `message` says what to do beside the field. */
export type CreateRecipeProblem = { field: CreateRecipeField; label: string; message: string }

/** Everything still missing before the recipe can be created, all at once rather than one per attempt. */
export function createRecipeProblems(
  draft: Pick<CreateRecipeDraft, 'title' | 'mode' | 'recipeText'>,
  chosenFile: { error?: string } | null,
): CreateRecipeProblem[] {
  const problems: CreateRecipeProblem[] = []
  if (!draft.title.trim()) {
    problems.push({ field: 'title', label: 'Recipe name', message: 'Give your recipe a name.' })
  }
  if (draft.mode === 'ai' && !draft.recipeText.trim()) {
    problems.push({
      field: 'recipeText',
      label: 'How you cook it',
      message: 'Describe the dish and how you cook it, so AI can write its steps.',
    })
  }
  if (draft.mode === 'import' && (!chosenFile || chosenFile.error)) {
    problems.push({
      field: 'file',
      label: 'Recipe file',
      message: chosenFile ? 'Choose a recipe file that can be imported.' : 'Choose a recipe file to import.',
    })
  }
  return problems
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
