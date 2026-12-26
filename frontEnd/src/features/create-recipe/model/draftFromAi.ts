import type { RecipeDraft } from '../../../api/assistantApi'
import { draftToCreateRecipe } from '../../../../../packages/core/src/recipe/creator/draftToCreateRecipe.ts'
import { createChatPrompt } from './createChat.ts'
import { COOKING_TEXT_LIMIT, type CreateRecipeDraft } from './createRecipeDraft.ts'

/** The form with an AI recipe filled in. The saved recipe and the chat stay with the form. */
export function draftFromAi(current: CreateRecipeDraft, recipe: RecipeDraft): CreateRecipeDraft {
  const filled = draftToCreateRecipe(recipe)
  const next = { ...current, ...filled, recipeText: filled.recipeText.slice(0, COOKING_TEXT_LIMIT) }
  // The chat already covered this recipe: opening it again shouldn't offer to ask for it once more.
  return { ...next, chat: { ...current.chat, prompt: createChatPrompt(next) } }
}
