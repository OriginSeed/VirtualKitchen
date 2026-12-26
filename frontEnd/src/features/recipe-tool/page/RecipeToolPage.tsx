import { useCallback, useEffect, useState } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router-dom'
import { AssistantApi, RecipeApi, RecipeDetailApi, RecipeVersionApi } from '../../../api'
import type { DerivedNutrition, NutritionInfo, RecipeDetail } from '../../../types/recipe'
import { RecipeSessionProvider } from '../session/RecipeSessionProvider'
import NutritionRefresher from '../session/NutritionRefresher'
import '../editor/styles/RecipeProcessCanvas.css'
import RecipeToolNavbar from './RecipeToolNavbar'
import RecipeEditorView from '../editor/components/RecipeEditorView'
import RecipeViewPage from '../view/components/RecipeViewPage'
import { recipeToolPath, type RecipeToolView } from '../recipeToolRoutes'
import { useAddToMyRecipes } from './useAddToMyRecipes'
import EditRecipeDetailsModal, { type RecipeDetailsDraft } from './EditRecipeDetailsModal'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { forgetRecipeLocalState } from '../session/forgetRecipeLocalState'
import { changedDetails } from '@vk/core/recipe/model/changedDetails'
import { deletingRecipe } from '@vk/core/recipe/model/deletingRecipe'
import { errorMessage } from '../../../shared/errors'
import { useShare } from '../../../shared/components/share/shareContext'
import { ErrorState } from '../../../shared/components/page'
import type { ReadinessIssue } from '../model/recipeReadiness'
import '../../../shared/components/page/page.css'
import { PHONE_MAX_WIDTH, useRecipeEditorUnsupported, useViewport } from '../../../shared/hooks/useViewport'
import { pageTitle } from '../../../shared/a11y/pageTitle'
import EditorNotSupportedNotice from './EditorNotSupportedNotice'
import ReadinessIssuesSheet from './ReadinessIssuesSheet'
import StepListEditor from './StepListEditor'
import RecipeAiHost, { type AiStepsChanged } from './RecipeAiHost'
import RecipeOutline from './RecipeOutline'
import RecipePhoneBar from './RecipePhoneBar'
import { RecipeAiWorkflowApi } from '../../../api/recipeAiWorkflowApi'
import { workflowJobKey } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { isMakingCardOpen, makingRecipe, type ClosedMakingCard } from '../workflow/model/makingRecipe'
import RecipeAssistantPanel from '../../assistant/components/RecipeAssistantPanel'
import { clearPendingAiEdit, peekPendingAiEdit, type PendingAiEdit } from '../../assistant/model/pendingAiEdit'

/** The "Making your recipe" cards the user closed, kept while the app is open so coming back doesn't reopen them. */
const closedCards = new Map<number, ClosedMakingCard>()

type RecipeToolPageProps = {
  recipeId: number
  currentUserId: number
  /** From the route; undefined on the bare `/tool` URL, which lands on the Recipe Process (read mode). */
  view?: RecipeToolView
  /** Leaves the recipe, back to the list it was opened from. */
  onBack: () => void
}

/**
 * The recipe page: one header above one of two views of the same recipe, each its own route (see recipeToolRoutes.ts):
 * - Recipe: the recipe to read and cook from (RecipeViewPage), with the "Making your recipe" card while AI works;
 * - Edit steps: the canvas (RecipeEditorView), or a list of steps on phones (StepListEditor).
 * Both read the one RecipeSessionProvider below, so the Recipe always shows the latest steps. AI results land in
 * RecipeAiHost, whichever view is open.
 */
export default function RecipeToolPage({ recipeId, currentUserId, view, onBack }: RecipeToolPageProps) {
  const [recipe, setRecipe] = useState<RecipeDetail | null>(null)
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [loadAttempt, setLoadAttempt] = useState(0)
  const confirm = useConfirm()
  const { notifySuccess, notifyError } = useNotifications()
  const { shareRecipe } = useShare()
  const [editingDetails, setEditingDetails] = useState(false)
  // The editor mounts on first visit and then stays mounted (hidden while reading the Recipe), so switching tabs
  // never loses its canvas state — undo history, selection, the open process. Not mounted up front: React Flow
  // shouldn't initialise inside a hidden container. Phones edit the steps as a list instead, and the editor never
  // mounts there. If a wider window narrows to phone size after the editor mounted, it just hides.
  const editorUnsupported = useRecipeEditorUnsupported()
  const [editorMounted, setEditorMounted] = useState(view === 'editor' && !editorUnsupported)
  if (view === 'editor' && !editorMounted && !editorUnsupported) setEditorMounted(true)
  const phone = useViewport().width <= PHONE_MAX_WIDTH
  const navigate = useNavigate()
  const location = useLocation()
  // Something to finish, opened in the editor from a "Show me".
  const [issueFocusRequest, setIssueFocusRequest] = useState<{ issue: ReadinessIssue; token: number } | null>(null)
  const showIssue = useCallback((issue: ReadinessIssue) => {
    setIssueFocusRequest({ issue, token: Date.now() })
    navigate(recipeToolPath(recipeId, 'editor'))
  }, [navigate, recipeId])
  // Phones have no editor to show an issue in, so the readiness badge and "Show me" open the issue list instead.
  const [issuesSheetOpen, setIssuesSheetOpen] = useState(false)
  const openIssuesSheet = useCallback(() => setIssuesSheetOpen(true), [])
  // `fromRecipe`: closing the phone's step list then goes back, instead of leaving a second copy in the history.
  const editSteps = useCallback(() => navigate(recipeToolPath(recipeId, 'editor'), { state: { fromRecipe: true } }), [navigate, recipeId])
  const closeStepList = () => {
    if ((location.state as { fromRecipe?: boolean } | null)?.fromRecipe) navigate(-1)
    else navigate(recipeToolPath(recipeId, 'process'), { replace: true })
  }

  // --- the AI run for this recipe ---

  const jobTracker = useJobTracker()
  const making = makingRecipe(useTrackedJob(workflowJobKey(recipeId))?.job)
  const [closedCard, setClosedCard] = useState<ClosedMakingCard | null>(() => closedCards.get(recipeId) ?? null)
  const makingCardOpen = isMakingCardOpen(making, closedCard)
  const closeMakingCard = () => {
    if (!making) return
    const closed = { workflowId: making.workflowId, phase: making.phase }
    closedCards.set(recipeId, closed)
    setClosedCard(closed)
  }
  const openMakingCard = () => {
    closedCards.delete(recipeId)
    setClosedCard(null)
    navigate(recipeToolPath(recipeId, 'process'))
  }
  // Finished behind a closed card: the toast has said so, and there is nothing left to show.
  const finishedUnseen = making?.phase === 'done' && !makingCardOpen ? making.workflowId : null
  useEffect(() => {
    if (!finishedUnseen) return
    jobTracker.dismiss(workflowJobKey(recipeId))
    RecipeAiWorkflowApi.dismiss(recipeId, finishedUnseen).catch(() => {})
  }, [finishedUnseen, jobTracker, recipeId])
  const [aiStepsChanged, setAiStepsChanged] = useState<AiStepsChanged | null>(null)

  // A step picked on the Recipe Process page: the editor opens on it (selected and centred).
  const [stepFocusRequest, setStepFocusRequest] = useState<{ processId: number; nodeId: string; token: number } | null>(null)
  const openStep = useCallback((processId: number, nodeId: string) => {
    setStepFocusRequest({ processId, nodeId, token: Date.now() })
    navigate(recipeToolPath(recipeId, 'editor'))
  }, [navigate, recipeId])

  // Ask AI, and changes picked there: for this version, or handed over from the version they came from (a new version
  // or a copy). RecipeAiHost has them worked out and checked.
  const [assistantOpen, setAssistantOpen] = useState(false)
  const askAi = useCallback(() => setAssistantOpen(true), [])
  const [aiEditRequest, setAiEditRequest] = useState<(PendingAiEdit & { token: number }) | null>(() => {
    const handedOver = peekPendingAiEdit(recipeId)
    return handedOver ? { ...handedOver, token: Date.now() } : null
  })
  useEffect(() => { clearPendingAiEdit(recipeId) }, [recipeId])
  // The tab title names the recipe and the view (WCAG 2.4.2); App's RouteTitle leaves recipe routes to this page.
  const recipeName = recipe?.name
  useEffect(() => {
    const page = view === 'editor' ? 'Edit steps' : 'Recipe'
    document.title = pageTitle(recipeName ? `${recipeName} · ${page}` : page)
  }, [recipeName, view])
  const editThisVersion = useCallback((edit: PendingAiEdit) => setAiEditRequest({ ...edit, token: Date.now() }), [])
  const handleAiEditApplied = useCallback(() => {
    const source = aiEditRequest?.source
    if (!source) return
    AssistantApi.markApplied(source.recipeId, source.messageId, source.suggestionIds, recipeId)
      .catch((error) => console.error('Unable to record the applied improvements:', error))
  }, [aiEditRequest, recipeId])

  useEffect(() => {
    let cancelled = false
    // No sync setLoading(true) here: `loading` already starts true (useState(true) above) and "Try again" sets it
    // itself; the caller (App.tsx's RecipeToolRoute) keys this component by recipeId, so a different recipe means
    // a fresh mount (fresh initial state) rather than this effect re-running in place on an existing instance.
    RecipeDetailApi.getRecipeDetail(recipeId)
      .then(async (result) => {
        // Every recipe the owner opens gets its MAIN process before the session below loads, so
        // the tool always opens on MAIN. The endpoint is idempotent (safe to race, e.g. StrictMode's
        // double effect). Runs before RecipeSessionProvider mounts (it only mounts
        // once `loading` is false), so the session's single process load already includes it.
        if (result.mainProcessId == null && result.createdBy === currentUserId) {
          try {
            const main = await RecipeDetailApi.createMainProcess(recipeId)
            return { ...result, mainProcessId: main.id }
          } catch (error) {
            // Not fatal: the Recipe Editor tab still offers "Create Main Process" / AI generation.
            console.error('Unable to prepare this recipe\'s main process:', error)
          }
        }
        return result
      })
      .then((result) => {
        if (!cancelled) {
          setRecipe(result)
          setLoadError(null)
        }
      })
      .catch((error) => {
        if (!cancelled) {
          setLoadError(errorMessage(error, 'Unable to load this recipe'))
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [recipeId, currentUserId, loadAttempt])
  const retryLoad = () => {
    setLoading(true)
    setLoadError(null)
    setLoadAttempt((attempt) => attempt + 1)
  }

  const isOwner = recipe != null && recipe.createdBy != null && recipe.createdBy === currentUserId
  // Someone else's public recipe stays read-only until the reader adds their own copy.
  const addToMyRecipes = useAddToMyRecipes(recipe, isOwner, currentUserId)

  const handleMainProcessChanged = useCallback((mainProcessId: number) => {
    setRecipe((current) => (current ? { ...current, mainProcessId } : current))
  }, [])

  const handleNutritionSaved = useCallback((nutrition: NutritionInfo | null, derived?: DerivedNutrition | null) => {
    // Saving can change the servings, which the backend recalculates the per-serving estimate for.
    setRecipe((current) => (current
      ? { ...current, nutrition, ...(derived !== undefined ? { derivedNutrition: derived } : {}) }
      : current))
  }, [])

  const handleNutritionRefreshed = useCallback((derivedNutrition: DerivedNutrition | null) => {
    setRecipe((current) => (current ? { ...current, derivedNutrition } : current))
  }, [])

  const patchRecipe = useCallback((patch: Partial<RecipeDetail>) => {
    setRecipe((current) => (current ? { ...current, ...patch } : current))
  }, [])

  const savePreparationNotes = useCallback(async (preparationNotes: string | null) => {
    const updated = await RecipeApi.updatePreparationNotes(recipeId, preparationNotes)
    setRecipe((current) => (current ? { ...current, preparationNotes: updated.preparationNotes ?? null } : current))
    notifySuccess(updated.preparationNotes ? 'Preparation notes saved for this recipe.' : 'Preparation notes reset to the default.')
  }, [recipeId, notifySuccess])

  // --- owner actions (the header's ⋯ menu) ---

  const saveDetails = async (details: RecipeDetailsDraft) => {
    const changes = changedDetails(recipe ?? details, details)
    if (Object.keys(changes).length > 0) {
      const updated = await RecipeApi.updateRecipe(recipeId, changes)
      setRecipe((current) => (current ? { ...current, name: updated.name, description: updated.description } : current))
    }
    setEditingDetails(false)
    notifySuccess('Recipe details saved.')
  }

  const toggleVisibility = async (blockers: number) => {
    if (!recipe) return
    const makingPublic = recipe.visibility !== 'PUBLIC'
    // Recipes are shared so others can reproduce them: say so when this one isn't finished yet.
    const unfinished = makingPublic && blockers > 0
      ? `\n\nHeads up: this recipe still has ${blockers} ${blockers === 1 ? 'issue' : 'issues'} to fix, so others may not be able to follow or cook it yet.`
      : ''
    const confirmed = await confirm({
      eyebrow: makingPublic ? 'Publish recipe' : 'Make private',
      title: makingPublic ? 'Publish this recipe?' : 'Make this recipe private?',
      message: makingPublic
        ? `Anyone will be able to find this recipe and add a copy of it to their own recipes. You can make it private again at any time.${unfinished}`
        : 'Other people will no longer be able to find or add this recipe. Copies they already added stay theirs.',
      confirmLabel: makingPublic ? (blockers > 0 ? 'Publish anyway' : 'Publish') : 'Make private',
      tone: 'default',
    })
    if (!confirmed) return
    try {
      const updated = await RecipeApi.updateVisibility(recipeId, makingPublic ? 'PUBLIC' : 'PRIVATE')
      setRecipe((current) => (current ? { ...current, visibility: updated.visibility } : current))
      if (makingPublic) {
        void shareRecipe({
          id: recipeId,
          name: recipe?.name ?? updated.name,
          source: 'published',
          intro: 'Recipe published: others can now find it. Share it with friends too?',
        })
      } else {
        notifySuccess('Recipe is now private. Its share link no longer works.')
      }
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to update recipe visibility'))
    }
  }

  const deleteRecipe = async () => {
    if (!recipe) return
    // Deleting the recipe deletes every version, so local state for each of them goes too.
    const versionIds = await RecipeVersionApi.list(recipeId)
      .then((versions) => versions.map((version) => version.id))
      .catch(() => null)
    // Never sounds like less than what will go: without the list, there may be more versions.
    const versionNote = versionIds === null ? 'The recipe with every version of it, their'
      : versionIds.length > 1 ? `All ${versionIds.length} versions of the recipe, their` : 'The recipe, its'
    const confirmed = await confirm({
      eyebrow: 'Delete recipe',
      title: `Delete "${recipe.name}"?`,
      message:
        `${versionNote} steps, pictures and voice will be permanently removed. This cannot be undone.`,
      confirmLabel: 'Delete recipe',
    })
    if (!confirmed) return
    try {
      await deletingRecipe(RecipeApi.deleteRecipe(recipeId))
      // Unsaved Recipe Tool changes left on this device for a deleted recipe can never be recovered.
      for (const id of new Set([recipeId, ...(versionIds ?? [])])) {
        forgetRecipeLocalState(id)
        jobTracker.forgetRecipe(id)
      }
      notifySuccess('Recipe deleted.')
      onBack()
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to delete recipe'))
    }
  }

  const share = () => {
    if (recipe) void shareRecipe({ id: recipeId, name: recipe.name, source: 'recipe_tool' })
  }

  if (loading) {
    // The Create page hands the name over, so a new recipe is named from the first moment.
    const known = location.state as { recipeName?: string; recipeDescription?: string } | null
    return (
      <div className="flow-canvas-container flex h-full w-full flex-col" style={{ background: 'var(--flow-surface-muted)' }}>
        <div className="rt-navbar">
          <div className="rt-navbar-left">
            <button type="button" className="rt-button" onClick={onBack} aria-label="Back to recipes">←</button>
            {known?.recipeName && <span className="rt-recipe-name">{known.recipeName}</span>}
          </div>
        </div>
        <RecipeOutline name={known?.recipeName} description={known?.recipeDescription} />
      </div>
    )
  }

  if (loadError || !recipe) {
    return (
      <div className="flex h-full w-full items-center justify-center p-4">
        <div style={{ width: 'min(100%, 520px)' }}>
          <ErrorState
            title="This recipe couldn’t be opened"
            message={loadError ?? 'It may have been deleted, or made private by its author.'}
            onRetry={retryLoad}
          />
          <div className="mt-4 flex justify-center">
            <button type="button" className="vk-btn vk-btn-secondary" onClick={onBack}>← Back to recipes</button>
          </div>
        </div>
      </div>
    )
  }

  // A recipe always opens in read mode (the Recipe Process); only its owner can switch to the editor.
  if (!view || (view === 'editor' && !isOwner)) {
    return <Navigate to={recipeToolPath(recipeId, 'process')} replace />
  }

  return (
    <RecipeSessionProvider recipeId={recipeId} canEdit={isOwner} detail={recipe} onDetailRefreshed={setRecipe}>
      <NutritionRefresher recipeId={recipeId} derived={recipe.derivedNutrition} onRefreshed={handleNutritionRefreshed} />
      {/* `flow-canvas-container` strips .kitchen-body's ambient page padding/scroll (see
          KitchenLayout.css) so the editor's canvas can use the full available area edge-to-edge;
          the Recipe Process manages its own padding/scroll. */}
      <div className="flow-canvas-container flex h-full w-full flex-col" style={{ background: 'var(--flow-surface-muted)' }}>
        <RecipeToolNavbar
          recipe={recipe}
          readOnly={!isOwner}
          addToMyRecipes={addToMyRecipes}
          onBack={onBack}
          onShowIssue={isOwner ? (editorUnsupported ? openIssuesSheet : showIssue) : undefined}
          onEditDetails={isOwner ? () => setEditingDetails(true) : undefined}
          onToggleVisibility={isOwner ? (blockers) => void toggleVisibility(blockers) : undefined}
          onShare={share}
          onDeleteRecipe={isOwner ? () => void deleteRecipe() : undefined}
          view={view}
          onRecipeChange={isOwner ? patchRecipe : undefined}
          onAskAi={() => setAssistantOpen((open) => !open)}
          assistantOpen={assistantOpen}
          making={isOwner && making?.pill && !(view === 'process' && makingCardOpen) ? making : null}
          onOpenMakingCard={openMakingCard}
          writing={making?.phase === 'writing'}
        />

        {isOwner && (
          <RecipeAiHost
            recipeId={recipeId}
            onMainProcessChanged={handleMainProcessChanged}
            aiEditRequest={aiEditRequest}
            onAiEditApplied={handleAiEditApplied}
            onStepsChanged={setAiStepsChanged}
            onAskAi={askAi}
            offerUndo={view === 'process'}
          />
        )}

        {assistantOpen && (
          <RecipeAssistantPanel
            recipe={recipe}
            isOwner={isOwner}
            onClose={() => setAssistantOpen(false)}
            onEditThisVersion={editThisVersion}
          />
        )}

        <EditRecipeDetailsModal
          recipe={editingDetails ? recipe : null}
          onSave={saveDetails}
          onClose={() => setEditingDetails(false)}
        />

        {/* A window narrowed to phone size while the canvas is open: the canvas keeps its own copy of the steps, so the
            list below can't edit them at the same time. */}
        {view === 'editor' && editorUnsupported && editorMounted && (
          <EditorNotSupportedNotice processPath={recipeToolPath(recipeId, 'process')} />
        )}

        {editorMounted && isOwner && (
          <div
            className={`min-h-0 flex-1${view === 'editor' && !editorUnsupported ? ' rt-editor-active' : ''}`}
            style={{ display: view === 'editor' && !editorUnsupported ? 'flex' : 'none', flexDirection: 'column' }}
          >
            <RecipeEditorView
              recipeId={recipeId}
              recipeName={recipe.name}
              isOwner={isOwner}
              onMainProcessChanged={handleMainProcessChanged}
              preparationNotes={recipe.preparationNotes ?? null}
              onSavePreparationNotes={isOwner ? savePreparationNotes : undefined}
              issueFocusRequest={issueFocusRequest}
              stepFocusRequest={stepFocusRequest}
              aiStepsChanged={aiStepsChanged}
              onAskAi={askAi}
            />
          </div>
        )}

        {view === 'process' && (
          <RecipeViewPage
            recipe={recipe}
            isOwner={isOwner}
            onNutritionSaved={handleNutritionSaved}
            onOwnerNotesSaved={(ownerNotes) => patchRecipe({ ownerNotes })}
            onOpenStep={editorUnsupported ? undefined : openStep}
            onEditSteps={editSteps}
            onAskAi={askAi}
            making={isOwner ? making : null}
            makingCardOpen={makingCardOpen}
            onCloseMakingCard={closeMakingCard}
            onShowIssue={editorUnsupported ? openIssuesSheet : showIssue}
          />
        )}

        {phone && view === 'process' && (
          <RecipePhoneBar
            recipe={recipe}
            onAskAi={askAi}
            onEditSteps={isOwner ? editSteps : undefined}
            addToMyRecipes={addToMyRecipes}
          />
        )}

        {issuesSheetOpen && (
          <ReadinessIssuesSheet
            onClose={() => setIssuesSheetOpen(false)}
            onEditSteps={() => { setIssuesSheetOpen(false); editSteps() }}
          />
        )}

        {/* Only while the canvas isn't mounted: both edit the same processes, and the canvas keeps its own copy. */}
        {view === 'editor' && editorUnsupported && !editorMounted && (
          <StepListEditor
            recipeId={recipeId}
            onClose={closeStepList}
            onMainProcessChanged={handleMainProcessChanged}
            onAskAi={() => { closeStepList(); askAi() }}
          />
        )}
      </div>
    </RecipeSessionProvider>
  )
}
