import { useEffect, useRef, useState, useSyncExternalStore } from 'react'
import { httpStatusOf, RecipeApi, RecipeDetailApi } from '../../api'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { clearDraft, writeDraft } from '../../shared/drafts/draftStore'
import { errorMessage } from '../../shared/errors'
import { createChatDraftKey, CREATE_CHAT_OPTIONS_KEY } from '../assistant/model/createChatDrafts'
import {
  createRecipeFromFile, createWorkflowTaskSelection, describeMissingAssets, recipeHasSteps, toTaskSelectionRequest,
  useJobTracker, type RecipeFile,
} from '../recipe-tool'
import type { CreateRecipeDraft } from './model/createRecipeDraft'
import { createRecipeWithAi, type CreateRecipePhase } from './model/createRecipeRun'
import { OWN_CREATE_DRAFT } from './ownCreateDraft'

export type CreatePhase = CreateRecipePhase | 'importing'

type Props = {
  /** The attempt got further: the form keeps what the next one needs, so trying again doesn't make a second recipe. */
  onProgress: (draft: CreateRecipeDraft) => void
  /** Everything is in place: open the recipe. `note` says what an import had to leave out. */
  onDone: (recipeId: number, note: string | null) => void
}

/** Forgets the form and its chat's unsent text and options, so the next recipe starts clean. */
export const forgetCreateRecipeDrafts = (chatId?: string) =>
  [OWN_CREATE_DRAFT, createChatDraftKey(chatId), CREATE_CHAT_OPTIONS_KEY].forEach((key) => clearDraft(key))

/**
 * The recipe being created. It lives outside the page: the user may leave while it runs, and a page opened again
 * meanwhile shows it too instead of offering to create the same recipe once more.
 */
let running: CreatePhase | null = null
/** The recipe is created and its page is about to replace this one, which looks busy until then. */
let opening = false
const listeners = new Set<() => void>()
const setRunning = (phase: CreatePhase | null) => {
  running = phase
  opening = false
  listeners.forEach((listener) => listener())
}
const subscribe = (listener: () => void) => {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

/** The Create page that is open right now, which hears how it went; null once the user left. */
let openPage: (Props & { onError: (message: string) => void }) | null = null

/** Creates the recipe while the Create page waits. The page is left only once everything it needs is in place. */
export function useCreateRecipe({ onProgress, onDone }: Props) {
  const tracker = useJobTracker()
  const { notifyError, notifySuccess } = useNotifications()
  const phase = useSyncExternalStore(subscribe, () => running)
  const [error, setError] = useState<string | null>(null)
  const page = useRef({ onProgress, onDone })
  useEffect(() => { page.current = { onProgress, onDone } }, [onProgress, onDone])

  useEffect(() => {
    const own = {
      onProgress: (draft: CreateRecipeDraft) => page.current.onProgress(draft),
      onDone: (recipeId: number, note: string | null) => page.current.onDone(recipeId, note),
      onError: setError,
    }
    openPage = own
    return () => {
      if (openPage === own) openPage = null
      if (opening) setRunning(null)
    }
  }, [])

  const run = async (draft: CreateRecipeDraft, firstPhase: CreatePhase, work: () => Promise<{ recipeId: number; note: string | null }>) => {
    // Set at once, so a fast double click doesn't create a copy.
    if (running) return
    setRunning(firstPhase)
    setError(null)
    const name = `“${draft.title.trim()}”`
    try {
      const { recipeId, note } = await work()
      forgetCreateRecipeDrafts(draft.chat.id)
      if (openPage) {
        opening = true
        openPage.onDone(recipeId, note)
      } else {
        setRunning(null)
        notifySuccess(`${name} is created. You can find it in your recipes.`)
      }
    } catch (caught) {
      setRunning(null)
      const message = errorMessage(caught, 'Unable to create the recipe')
      if (openPage) openPage.onError(message)
      else notifyError(`${name} could not be created. ${message} Open “Create a recipe” to try again.`)
    }
  }

  const createWithAi = (draft: CreateRecipeDraft) => run(draft, 'saving', async () => {
    const recipeId = await createRecipeWithAi(draft, {
      createRecipe: (details) => RecipeApi.createRecipe(details),
      updateRecipe: (id, details) => RecipeApi.updateRecipe(id, details),
      hasSteps: recipeHasSteps,
      createMainProcess: (id) => RecipeDetailApi.createMainProcess(id),
      setServings: (id, servings) => RecipeDetailApi.updateNutrition(id, { servings }),
      startAi: (id, recipeText) => tracker.startWorkflow(id, {
        selection: toTaskSelectionRequest(createWorkflowTaskSelection(true)), recipeText,
      }),
      statusOf: httpStatusOf,
      newRequestId: () => crypto.randomUUID(),
    }, {
      onPhase: setRunning,
      onProgress: (progress) => {
        const saved = { ...draft, ...progress }
        // Written here too: a page the user already left no longer saves its state.
        writeDraft(OWN_CREATE_DRAFT, saved)
        openPage?.onProgress(saved)
      },
    })
    return { recipeId, note: null }
  })

  const createFromFile = (doc: RecipeFile, requestId: string, draft: CreateRecipeDraft) => run(draft, 'importing', async () => {
    const imported = await createRecipeFromFile(doc, draft.title.trim(), draft.description.trim(), requestId)
    return { recipeId: imported.recipeId, note: describeMissingAssets(imported) }
  })

  return { phase, error, clearError: () => setError(null), createWithAi, createFromFile }
}
