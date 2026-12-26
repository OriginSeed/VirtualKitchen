import type { CreateRecipeDraft } from './model/createRecipeDraft'

export const CREATE_RECIPE_PATH = '/kitchen/create'

/** What another page can hand to the Create page along with the navigation. */
export type CreateRecipeLocationState = {
  /** The form was just filled in from an AI recipe; this is what it held before, for Undo. */
  replacedDraft?: CreateRecipeDraft
  /** Open the AI chat with this question ready to send (e.g. from a search that found nothing). */
  ask?: string
}
