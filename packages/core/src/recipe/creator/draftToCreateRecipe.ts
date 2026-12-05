/**
 * Turns a recipe-creator draft into what the "New recipe → Create with AI" dialog needs: a title, a short
 * description and the recipe text that AI process generation reads. The text format matches the backend's
 * RecipeDraftText (ai/assistant/RecipeDraftText.java).
 */

import type { DraftIngredient, RecipeDraft } from '../../api/assistantApi'

/** Server limits for a new recipe (InputLimits.NAME, DESCRIPTION, RECIPE_TEXT). */
export const RECIPE_TITLE_LIMIT = 200
export const RECIPE_DESCRIPTION_LIMIT = 2000
export const RECIPE_TEXT_LIMIT = 8000

export interface CreateRecipeFromDraft {
  title: string
  description: string
  recipeText: string
}

const clip = (text: string, max: number) => (text.length <= max ? text : `${text.slice(0, max - 1).trimEnd()}…`)

const has = (value: string | null | undefined): value is string => Boolean(value && value.trim())

export function ingredientLine(ingredient: DraftIngredient): string {
  const parts = [ingredient.quantity, ingredient.unit, ingredient.name].filter(has).map((p) => p.trim())
  const note = has(ingredient.note) ? ` (${ingredient.note.trim()})` : ''
  return `${parts.join(' ')}${note}`
}

/** "Serves 4 · About 45 minutes", or the part that is known, or "". */
export function draftMeta(draft: Pick<RecipeDraft, 'servings' | 'totalMinutes'>): string {
  return [
    draft.servings ? `Serves ${draft.servings}` : '',
    draft.totalMinutes ? `About ${draft.totalMinutes} minutes` : '',
  ].filter(Boolean).join(' · ')
}

export function draftToRecipeText(draft: RecipeDraft): string {
  const out: string[] = []
  if (has(draft.description)) out.push(draft.description.trim(), '')
  const meta = draftMeta(draft)
  if (meta) out.push(meta, '')
  out.push('Ingredients:', ...(draft.ingredients ?? []).map((i) => `- ${ingredientLine(i)}`), '')
  out.push('Steps:', ...(draft.steps ?? []).map((step, n) => `${n + 1}. ${step}`))
  const tips = draft.tips ?? []
  if (tips.length > 0) out.push('', 'Tips:', ...tips.map((tip) => `- ${tip}`))
  return out.join('\n').trim()
}

export function draftToCreateRecipe(draft: RecipeDraft): CreateRecipeFromDraft {
  return {
    title: clip(draft.title.trim(), RECIPE_TITLE_LIMIT),
    description: clip((draft.description ?? '').trim(), RECIPE_DESCRIPTION_LIMIT),
    recipeText: clip(draftToRecipeText(draft), RECIPE_TEXT_LIMIT),
  }
}
