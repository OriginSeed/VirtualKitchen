import type { AssistantMessage, RecipeDraft } from '../../../api/assistantApi'
import { draftToRecipeText, RECIPE_TEXT_LIMIT } from '../../../../../packages/core/src/recipe/creator/draftToCreateRecipe.ts'

const MAX_LABEL = 60

/** What a recipe card in a recipe's chat can do: be applied to the open recipe, or only become a new recipe. */
export type DraftUse = 'APPLY_OWNER' | 'APPLY_READER' | 'NEW_RECIPE'

/** Another dish is never applied to the open recipe, so it can't overwrite it by mistake. */
export function draftUse(message: Pick<AssistantMessage, 'differentDish'>, access: 'owner' | 'reader'): DraftUse {
  if (message.differentDish) return 'NEW_RECIPE'
  return access === 'owner' ? 'APPLY_OWNER' : 'APPLY_READER'
}

/** The text AI writes the steps from: the card with its title first, within the server's limit. */
export function draftGenerationText(draft: RecipeDraft): string {
  const text = `Recipe: ${draft.title.trim()}\n\n${draftToRecipeText(draft)}`
  return text.length <= RECIPE_TEXT_LIMIT ? text : text.slice(0, RECIPE_TEXT_LIMIT)
}

/** The new version's name: the method the card is about. */
export function draftVersionLabel(draft: Pick<RecipeDraft, 'title'>): string {
  const title = draft.title.trim()
  return title.length <= MAX_LABEL ? title : `${title.slice(0, MAX_LABEL - 1).trim()}…`
}

/** Asks for the whole recipe of one of the ideas in a recipe's chat. */
export const showIdeaPrompt = (title: string, differentDish: boolean) => (differentDish
  ? `Give me the full recipe and process for ${title}.`
  : `Show me how to make this recipe this way, with the full process: ${title}.`)
