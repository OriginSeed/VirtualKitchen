import { useEffect, useRef, useState } from 'react'
import { httpStatusOf, RecipeApi, RecipeDetailApi } from '../../api'
import { clearDraft, draftKeys, writeDraft } from '../../shared/drafts/draftStore'
import { errorMessage } from '../../shared/errors'
import {
  createRecipeFromFile, createWorkflowTaskSelection, describeMissingAssets, toTaskSelectionRequest, useJobTracker,
  type RecipeFile,
} from '../recipe-tool'
import type { CreateRecipeDraft } from './model/createRecipeDraft'
import { createRecipeWithAi, type CreateRecipePhase } from './model/createRecipeRun'

export type CreatePhase = CreateRecipePhase | 'importing'

type Props = {
  /** The recipe is saved: the form keeps its id, so trying again doesn't make a second one. */
  onSaved: (draft: CreateRecipeDraft) => void
  /** Everything is in place: open the recipe. `note` says what an import had to leave out. */
  onDone: (recipeId: number, note: string | null) => void
}

/** Forgets the form and its chat's unsent text and options, so the next recipe starts clean. */
export const forgetCreateRecipeDrafts = () =>
  [draftKeys.newRecipe(), 'assistant.create', 'assistant.create.options'].forEach((key) => clearDraft(key))

/** Creates the recipe while the Create page waits. The page is left only once everything it needs is in place. */
export function useCreateRecipe({ onSaved, onDone }: Props) {
  const tracker = useJobTracker()
  const [phase, setPhase] = useState<CreatePhase | null>(null)
  const [error, setError] = useState<string | null>(null)
  // A fast double click runs this twice before `phase` re-renders; the ref stops the second one from creating a copy.
  const inFlight = useRef(false)
  // The user may leave while it runs: it still finishes, but doesn't pull them back.
  const onPage = useRef(true)
  useEffect(() => {
    onPage.current = true
    return () => { onPage.current = false }
  }, [])

  const run = async (firstPhase: CreatePhase, work: () => Promise<{ recipeId: number; note: string | null }>) => {
    if (inFlight.current) return
    inFlight.current = true
    setError(null)
    setPhase(firstPhase)
    try {
      const { recipeId, note } = await work()
      forgetCreateRecipeDrafts()
      // Still "creating" on screen until the recipe page replaces this one.
      if (onPage.current) onDone(recipeId, note)
    } catch (caught) {
      setError(errorMessage(caught, 'Unable to create the recipe'))
      setPhase(null)
    } finally {
      inFlight.current = false
    }
  }

  const createWithAi = (draft: CreateRecipeDraft) => run('saving', async () => {
    const recipeId = await createRecipeWithAi(draft, {
      createRecipe: (details) => RecipeApi.createRecipe(details),
      updateRecipe: (id, details) => RecipeApi.updateRecipe(id, details),
      createMainProcess: (id) => RecipeDetailApi.createMainProcess(id),
      setServings: (id, servings) => RecipeDetailApi.updateNutrition(id, { servings }),
      startAi: (id, recipeText) => tracker.startWorkflow(id, {
        selection: toTaskSelectionRequest(createWorkflowTaskSelection(true)), recipeText,
      }),
      statusOf: httpStatusOf,
    }, {
      onPhase: setPhase,
      onSaved: (id) => {
        const saved = { ...draft, recipeId: id }
        // Written here too: a page the user already left no longer saves its state.
        writeDraft(draftKeys.newRecipe(), saved)
        onSaved(saved)
      },
    })
    return { recipeId, note: null }
  })

  const createFromFile = (doc: RecipeFile, draft: CreateRecipeDraft) => run('importing', async () => {
    const imported = await createRecipeFromFile(doc, draft.title.trim(), draft.description.trim())
    return { recipeId: imported.recipeId, note: describeMissingAssets(imported) }
  })

  return { phase, error, clearError: () => setError(null), createWithAi, createFromFile }
}
