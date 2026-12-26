import type { CreateRecipeDraft } from './createRecipeDraft'
import { aiRecipeText, servingsIn } from './recipeText.ts'

/** What the Create page is waiting for, while the user stays on it. */
export type CreateRecipePhase = 'saving' | 'starting'

export type CreateRecipeRunApi = {
  createRecipe: (details: { name: string; description: string }) => Promise<{ id: number }>
  updateRecipe: (recipeId: number, details: { name: string; description: string }) => Promise<unknown>
  /** Creates the recipe's main steps record; safe to repeat (the server returns the existing one). */
  createMainProcess: (recipeId: number) => Promise<unknown>
  /** Says how many people a new recipe serves, for its amounts in Cook and its nutrition per serving. */
  setServings: (recipeId: number, servings: number) => Promise<unknown>
  /** Starts the AI for steps, pictures and voice; joins the run when one is already open for the recipe. */
  startAi: (recipeId: number, recipeText: string) => Promise<unknown>
  statusOf: (error: unknown) => number | undefined
}

type CreateRecipeRunHooks = {
  onPhase?: (phase: CreateRecipePhase) => void
  /** The recipe exists now: remember it, so trying again after a failure doesn't make a second one. */
  onSaved?: (recipeId: number) => void
}

/**
 * Everything "Create recipe" does before the user leaves the page: save the recipe, add its main steps record and start
 * the AI. Throws when any part fails; running it again continues with the recipe the first attempt saved.
 */
export async function createRecipeWithAi(
  draft: Pick<CreateRecipeDraft, 'title' | 'description' | 'recipeText' | 'recipeId'>,
  api: CreateRecipeRunApi,
  { onPhase, onSaved }: CreateRecipeRunHooks = {},
): Promise<number> {
  const details = { name: draft.title.trim(), description: draft.description.trim() }
  onPhase?.('saving')

  let recipeId = draft.recipeId
  if (recipeId != null) {
    try {
      await api.updateRecipe(recipeId, details)
    } catch (error) {
      if (api.statusOf(error) !== 404) throw error
      recipeId = undefined // deleted since the last attempt
    }
  }
  if (recipeId == null) {
    const created = await api.createRecipe(details)
    if (!created.id) throw new Error('The recipe was created but could not be opened. You can find it in your recipes.')
    recipeId = created.id
    onSaved?.(recipeId)
  }
  await api.createMainProcess(recipeId)
  // After it, not beside it: both write the recipe's record.
  const servings = servingsIn(draft)
  if (servings !== undefined) await api.setServings(recipeId, servings)

  onPhase?.('starting')
  await api.startAi(recipeId, aiRecipeText(draft))
  return recipeId
}
