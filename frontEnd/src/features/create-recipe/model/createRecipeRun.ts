import type { CreateRecipeDraft } from './createRecipeDraft'
import { aiRecipeText, servingsIn } from './recipeText.ts'

/** What the Create page is waiting for, while the user stays on it. */
export type CreateRecipePhase = 'saving' | 'starting'

type RecipeDetails = { name: string; description: string }

export type CreateRecipeRunApi = {
  /** With a `clientRequestId` it saw before, the server returns the recipe it made for it. */
  createRecipe: (details: RecipeDetails & { clientRequestId: string }) => Promise<{ id: number; name?: string; description?: string }>
  updateRecipe: (recipeId: number, details: RecipeDetails) => Promise<unknown>
  /** Whether the recipe has steps already, or AI is making them. */
  hasSteps: (recipeId: number) => Promise<boolean>
  /** Creates the recipe's main steps record; safe to repeat (the server returns the existing one). */
  createMainProcess: (recipeId: number) => Promise<unknown>
  /** Says how many people a new recipe serves, for its amounts in Cook and its nutrition per serving. */
  setServings: (recipeId: number, servings: number) => Promise<unknown>
  /** Starts the AI for steps, pictures and voice; joins the run when one is already open for the recipe. */
  startAi: (recipeId: number, recipeText: string) => Promise<unknown>
  statusOf: (error: unknown) => number | undefined
  newRequestId: () => string
}

/** What an attempt learned that the next one needs, should this one fail. */
export type CreateRecipeProgress = Pick<CreateRecipeDraft, 'requestId' | 'recipeId' | 'savedText'>

type CreateRecipeRunHooks = {
  onPhase?: (phase: CreateRecipePhase) => void
  /** Remember this: trying again after a failure then doesn't make a second recipe. */
  onProgress?: (progress: CreateRecipeProgress) => void
}

/**
 * Everything "Create recipe" does before the user leaves the page: save the recipe, add its main steps record and start
 * the AI. Throws when any part fails; running it again continues with the recipe the first attempt saved, unless the
 * form is about something else by now and that recipe already has its steps.
 */
export async function createRecipeWithAi(
  draft: Pick<CreateRecipeDraft, 'title' | 'description' | 'recipeText' | 'requestId' | 'recipeId' | 'savedText'>,
  api: CreateRecipeRunApi,
  { onPhase, onProgress }: CreateRecipeRunHooks = {},
): Promise<number> {
  const details = { name: draft.title.trim(), description: draft.description.trim() }
  const text = aiRecipeText(draft)
  onPhase?.('saving')

  let recipeId = draft.recipeId
  if (recipeId != null) {
    try {
      if (await api.hasSteps(recipeId)) {
        // The last attempt did start the AI; only its answer got lost.
        if (draft.savedText === text) return recipeId
        recipeId = undefined
      } else {
        await api.updateRecipe(recipeId, details)
        onProgress?.({ requestId: draft.requestId, recipeId, savedText: text })
      }
    } catch (error) {
      if (api.statusOf(error) !== 404) throw error
      recipeId = undefined // deleted since the last attempt
    }
  }
  if (recipeId == null) {
    // A saved recipe that can't be used belongs to the last request, so this is a new one.
    const requestId = draft.recipeId == null && draft.requestId ? draft.requestId : api.newRequestId()
    onProgress?.({ requestId, recipeId: undefined, savedText: undefined })
    const created = await api.createRecipe({ ...details, clientRequestId: requestId })
    if (!created.id) throw new Error('The recipe was created but could not be opened. You can find it in your recipes.')
    recipeId = created.id
    onProgress?.({ requestId, recipeId, savedText: text })
    // Made by an attempt whose answer never arrived, with what the form said then.
    if (created.name !== details.name || (created.description ?? '') !== details.description) {
      await api.updateRecipe(recipeId, details)
    }
  }
  await api.createMainProcess(recipeId)
  // After it, not beside it: both write the recipe's record.
  const servings = servingsIn(draft)
  if (servings !== undefined) await api.setServings(recipeId, servings)

  onPhase?.('starting')
  await api.startAi(recipeId, text)
  return recipeId
}
