import { useCallback, useEffect, useState } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import { AssistantApi, RecipeApi, RecipeDetailApi, RecipeVersionApi } from '../../../api'
import type { DerivedNutrition, NutritionInfo, RecipeDetail } from '../../../types/recipe'
import { RecipeSessionProvider } from '../session/RecipeSessionProvider'
import NutritionRefresher from '../session/NutritionRefresher'
import '../editor/styles/RecipeProcessCanvas.css'
import RecipeToolNavbar from './RecipeToolNavbar'
import RecipeEditorView from '../editor/components/RecipeEditorView'
import RecipeViewPage from '../view/components/RecipeViewPage'
import { recipeToolPath, recipeWorkView, type RecipeToolView } from '../recipeToolRoutes'
import { useAddToMyRecipes } from './useAddToMyRecipes'
import EditRecipeDetailsModal, { type RecipeDetailsDraft } from './EditRecipeDetailsModal'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { forgetRecipeLocalState } from '../session/forgetRecipeLocalState'
import { errorMessage } from '../../../shared/errors'
import { useShare } from '../../../shared/components/share/shareContext'
import { ErrorState } from '../../../shared/components/page'
import type { ReadinessIssue } from '../model/recipeReadiness'
import '../../../shared/components/page/page.css'
import { useRecipeEditorUnsupported } from '../../../shared/hooks/useViewport'
import { pageTitle } from '../../../shared/a11y/pageTitle'
import EditorNotSupportedNotice from './EditorNotSupportedNotice'
import ReadinessIssuesSheet from './ReadinessIssuesSheet'
import StepListEditor from './StepListEditor'
import PhoneAiCreation, { type PhoneAiRequest } from './PhoneAiCreation'
import PhoneAiMenu from './PhoneAiMenu'
import RecipeStoryboardDialog from '../editor/components/RecipeStoryboardDialog'
import type { RecipeAiTaskType } from '../../../types/recipeAiWorkflow'
import RecipeAssistantPanel from '../../assistant/components/RecipeAssistantPanel'
import { clearPendingAiEdit, peekPendingAiEdit, type PendingAiEdit } from '../../assistant/model/pendingAiEdit'

export type OrderRecipeRequest = {
  recipeId: number
  recipeName: string
  servings?: number | null
  ensureReady: () => Promise<boolean>
}

type RecipeToolPageProps = {
  recipeId: number
  currentUserId: number
  /** From the route; undefined on the bare `/tool` URL, which lands on the Recipe Process (read mode). */
  view?: RecipeToolView
  /** Leaves the tool: owners back to My Recipes, readers back to Discover. */
  onBack: (isOwner: boolean) => void
  /**
   * "Order" (owners only); supplied by the app, since ordering is its own feature. `ensureReady` saves and checks
   * readiness — the app runs it before an order actually starts.
   */
  onOrderRecipe?: (order: OrderRecipeRequest) => void
  /** Id of the recipe an order is currently being started for, so the button can show progress. */
  orderingRecipeId?: number | null
  /** Opened right after "New recipe → Describe it for AI": the editor opens AI Recipe Creation straight away. */
  startAiCreation?: boolean
}

/**
 * The Recipe Tool page: an internal navbar (compact recipe metadata + the
 * two tool tabs) above a full-height content area showing one of two views
 * of the same recipe, each its own route (see recipeToolRoutes.ts):
 * - Recipe Editor — the React Flow process editor (RecipeEditorView), where
 *   the recipe is built and saved;
 * - Recipe Process — the human-readable recipe (ingredients, steps,
 *   nutrition) derived from that same process data (RecipeViewPage).
 * Both read the one RecipeSessionProvider below, so there's a single source
 * of truth and the Recipe Process always reflects the editor's latest content.
 */
export default function RecipeToolPage({
  recipeId, currentUserId, view, onBack, onOrderRecipe, orderingRecipeId, startAiCreation = false,
}: RecipeToolPageProps) {
  // Latched: the route drops `?start=ai` from the address straight away, before the editor has mounted.
  const [openAiCreationOnStart] = useState(startAiCreation)
  const [recipe, setRecipe] = useState<RecipeDetail | null>(null)
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState<string | null>(null)
  const confirm = useConfirm()
  const { notifySuccess, notifyError, notifyInfo } = useNotifications()
  const { shareRecipe } = useShare()
  const [editingDetails, setEditingDetails] = useState(false)
  // The editor mounts on first visit and then stays mounted (hidden while reading the Recipe
  // Process), so switching tabs never loses its canvas state — undo history, selection, the open
  // process. Not mounted up front: React Flow shouldn't initialise inside a hidden container.
  // Phones get a notice instead of the editor, which then never mounts there. If a wider window narrows to phone
  // size after the editor mounted, it just hides, so nothing is lost when it widens again.
  const editorUnsupported = useRecipeEditorUnsupported()
  const [editorMounted, setEditorMounted] = useState(view === 'editor' && !editorUnsupported)
  if (view === 'editor' && !editorMounted && !editorUnsupported) setEditorMounted(true)
  // An issue that blocked ordering or cook mode, opened in the editor from the dialog's "Show me".
  const navigate = useNavigate()
  const [issueFocusRequest, setIssueFocusRequest] = useState<{ issue: ReadinessIssue; token: number } | null>(null)
  const showIssue = useCallback((issue: ReadinessIssue) => {
    setIssueFocusRequest({ issue, token: Date.now() })
    navigate(recipeToolPath(recipeId, 'editor'))
  }, [navigate, recipeId])
  // Phones have no editor to show an issue in, so the readiness badge and "Show me" open the issue list instead.
  const [issuesSheetOpen, setIssuesSheetOpen] = useState(false)
  // Phones (no canvas): the step-list editor, over the Recipe Process.
  const [stepListOpen, setStepListOpen] = useState(false)
  const openIssuesSheet = useCallback(() => setIssuesSheetOpen(true), [])
  // Phones (no canvas): AI Recipe Creation and the recipe's visuals, opened from the AI menu or the status bar.
  const [aiRequest, setAiRequest] = useState<PhoneAiRequest | null>(null)
  const openPhoneAi = useCallback((tasks?: RecipeAiTaskType[]) => setAiRequest({ tasks, token: Date.now() }), [])
  const openPhoneFlow = useCallback(() => setAiRequest({ flow: true, token: Date.now() }), [])
  const [visualsOpen, setVisualsOpen] = useState(false)
  const openVisuals = useCallback(() => setVisualsOpen(true), [])

  // A step picked on the Recipe Process page: the editor opens on it (selected and centred).
  const [stepFocusRequest, setStepFocusRequest] = useState<{ processId: number; nodeId: string; token: number } | null>(null)
  const openStep = useCallback((processId: number, nodeId: string) => {
    setStepFocusRequest({ processId, nodeId, token: Date.now() })
    navigate(recipeToolPath(recipeId, 'editor'))
  }, [navigate, recipeId])

  // The recipe assistant, and improvements it asked for: either here (this version) or handed over from the version
  // they came from (a new version or a copy). The editor runs and reviews them, or PhoneAiCreation on phones.
  const [assistantOpen, setAssistantOpen] = useState(false)
  const [aiEditRequest, setAiEditRequest] = useState<(PendingAiEdit & { token: number }) | null>(() => {
    const handedOver = peekPendingAiEdit(recipeId)
    return handedOver ? { ...handedOver, token: Date.now() } : null
  })
  useEffect(() => { clearPendingAiEdit(recipeId) }, [recipeId])
  // The tab title names the recipe and the view (WCAG 2.4.2); App's RouteTitle leaves recipe routes to this page.
  const recipeName = recipe?.name
  useEffect(() => {
    const page = view === 'editor' && !editorUnsupported ? 'Edit steps' : 'Recipe'
    document.title = pageTitle(recipeName ? `${recipeName} · ${page}` : page)
  }, [recipeName, view, editorUnsupported])
  const editThisVersion = useCallback((edit: PendingAiEdit): boolean => {
    // The editor is open but hidden (its window was narrowed to phone size): its review couldn't be seen.
    if (editorUnsupported && editorMounted) {
      notifyInfo('Widen the window to apply this: the steps are open in the editor, which needs more room.')
      return false
    }
    setAiEditRequest({ ...edit, token: Date.now() })
    navigate(recipeToolPath(recipeId, recipeWorkView(editorUnsupported)))
    return true
  }, [navigate, recipeId, editorUnsupported, editorMounted, notifyInfo])
  // A request the phone page has taken must not run again if the window widens and the editor mounts.
  const [phoneAiEditToken, setPhoneAiEditToken] = useState<number | null>(null)
  const handleAiEditApplied = useCallback(() => {
    const source = aiEditRequest?.source
    if (!source) return
    AssistantApi.markApplied(source.recipeId, source.messageId, source.suggestionIds, recipeId)
      .catch((error) => console.error('Unable to record the applied improvements:', error))
  }, [aiEditRequest, recipeId])

  useEffect(() => {
    let cancelled = false
    // No sync setLoading(true) here: `loading` already starts true (useState(true) above), and this
    // effect's deps are just [recipeId] — the caller (App.tsx's RecipeToolRoute) keys this component
    // by recipeId, so a different recipe means a fresh mount (fresh initial state) rather than this
    // effect re-running in place on an existing instance.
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
  }, [recipeId, currentUserId])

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
    const updated = await RecipeApi.updateRecipe(recipeId, details)
    setRecipe((current) => (current ? { ...current, name: updated.name, description: updated.description } : current))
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
        ? `Anyone browsing Discover will be able to view this recipe and add a copy of it to their own kitchen. You can make it private again at any time.${unfinished}`
        : 'This recipe will be removed from Discover and other users will no longer be able to find or add it. Copies already added to other kitchens will not be affected.',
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
          intro: 'Recipe published: others can now find it in Discover. Share it with friends too?',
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
      .catch(() => [recipeId])
    const versionNote = versionIds.length > 1 ? `All ${versionIds.length} versions of the recipe, their` : 'The recipe, its'
    const confirmed = await confirm({
      eyebrow: 'Delete recipe',
      title: `Delete "${recipe.name}"?`,
      message:
        `${versionNote} processes and step images will be permanently removed from your kitchen. Orders already placed keep their own copy. This cannot be undone.`,
      confirmLabel: 'Delete recipe',
    })
    if (!confirmed) return
    try {
      await RecipeApi.deleteRecipe(recipeId)
      // Unsaved Recipe Tool changes left on this device for a deleted recipe can never be recovered.
      for (const id of new Set([recipeId, ...versionIds])) forgetRecipeLocalState(id)
      notifySuccess('Recipe deleted.')
      onBack(true)
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to delete recipe'))
    }
  }

  const share = () => {
    if (recipe) void shareRecipe({ id: recipeId, name: recipe.name, source: 'recipe_tool' })
  }

  if (loading) {
    return (
      <div className="flex h-full w-full flex-col items-center justify-center gap-3" style={{ color: 'var(--flow-text-muted)' }}>
        <span role="status">Loading recipe…</span>
        {/* Phones hide the kitchen bars here: keep a way back while the recipe loads. */}
        <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={() => onBack(true)}>← Back to recipes</button>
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
          />
          <div className="mt-4 flex justify-center">
            <button type="button" className="vk-btn vk-btn-secondary" onClick={() => onBack(true)}>← Back to My Recipes</button>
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
    <RecipeSessionProvider recipeId={recipeId} canEdit={isOwner}>
      <NutritionRefresher recipeId={recipeId} derived={recipe.derivedNutrition} onRefreshed={handleNutritionRefreshed} />
      {/* `flow-canvas-container` strips .kitchen-body's ambient page padding/scroll (see
          KitchenLayout.css) so the editor's canvas can use the full available area edge-to-edge;
          the Recipe Process manages its own padding/scroll. */}
      <div className="flow-canvas-container flex h-full w-full flex-col" style={{ background: 'var(--flow-surface-muted)' }}>
        <RecipeToolNavbar
          recipe={recipe}
          readOnly={!isOwner}
          addToMyRecipes={addToMyRecipes}
          onBack={() => onBack(isOwner)}
          onOrderRecipe={isOwner && onOrderRecipe
            ? (ensureReady) => onOrderRecipe({ recipeId: recipe.id, recipeName: recipe.name, servings: recipe.nutrition?.servings, ensureReady })
            : undefined}
          ordering={orderingRecipeId === recipe.id}
          onShowIssue={isOwner ? (editorUnsupported ? openIssuesSheet : showIssue) : undefined}
          onEditDetails={isOwner ? () => setEditingDetails(true) : undefined}
          onToggleVisibility={isOwner ? (blockers) => void toggleVisibility(blockers) : undefined}
          onShare={share}
          onDeleteRecipe={isOwner ? () => void deleteRecipe() : undefined}
          view={view}
          onRecipeChange={isOwner ? patchRecipe : undefined}
          onOpenAssistant={() => setAssistantOpen((open) => !open)}
          assistantOpen={assistantOpen}
        />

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

        {/* A phone: the editor isn't offered (it needs a tablet or computer screen). */}
        {view === 'editor' && isOwner && editorUnsupported && (
          <EditorNotSupportedNotice
            processPath={recipeToolPath(recipeId, 'process')}
            onEditDetails={() => setEditingDetails(true)}
            onEditSteps={isOwner && !editorMounted ? () => setStepListOpen(true) : undefined}
          />
        )}

        {/* Without the editor (phones, or before it is first opened), AI Recipe Creation runs from here: the draft is
            loaded into the recipe and reviewed as the Recipe Process list. The editor has its own once mounted. */}
        {isOwner && !editorMounted && (
          <PhoneAiCreation
            recipeId={recipeId}
            openOnStart={openAiCreationOnStart && editorUnsupported}
            request={aiRequest}
            onOpenVisuals={openVisuals}
            onMainProcessChanged={handleMainProcessChanged}
            aiEditRequest={editorUnsupported ? aiEditRequest : null}
            onAiEditTaken={setPhoneAiEditToken}
            onAiEditApplied={handleAiEditApplied}
          />
        )}

        {visualsOpen && isOwner && !editorMounted && (
          <RecipeStoryboardDialog recipeId={recipeId} onClose={() => setVisualsOpen(false)} />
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
              openAiCreationOnStart={openAiCreationOnStart}
              aiEditRequest={aiEditRequest?.token === phoneAiEditToken ? null : aiEditRequest}
              onAiEditApplied={handleAiEditApplied}
            />
          </div>
        )}

        {view === 'process' && (
          <RecipeViewPage
            recipe={recipe}
            isOwner={isOwner}
            addToMyRecipes={addToMyRecipes}
            onNutritionSaved={handleNutritionSaved}
            onOwnerNotesSaved={(ownerNotes) => patchRecipe({ ownerNotes })}
            onOpenStep={editorUnsupported ? undefined : openStep}
            editorAvailable={!editorUnsupported}
            onEditSteps={isOwner && !editorMounted ? () => setStepListOpen(true) : undefined}
            aiMenu={isOwner && editorUnsupported && !editorMounted
              ? <PhoneAiMenu recipeId={recipeId} onOpenAi={openPhoneAi} onOpenVisuals={openVisuals} onOpenFlow={openPhoneFlow} />
              : undefined}
            onCreateWithAi={isOwner && editorUnsupported && !editorMounted ? () => openPhoneAi(['PROCESS']) : undefined}
          />
        )}

        {issuesSheetOpen && (
          <ReadinessIssuesSheet
            onClose={() => setIssuesSheetOpen(false)}
            onEditSteps={isOwner && !editorMounted ? () => { setIssuesSheetOpen(false); setStepListOpen(true) } : undefined}
          />
        )}

        {/* Only while the canvas isn't mounted: both edit the same processes, and the canvas keeps its own copy. */}
        {stepListOpen && isOwner && !editorMounted && (
          <StepListEditor
            recipeId={recipeId}
            onClose={() => setStepListOpen(false)}
            onMainProcessChanged={handleMainProcessChanged}
            onOpenAi={openPhoneAi}
            onOpenVisuals={openVisuals}
            onOpenFlow={openPhoneFlow}
          />
        )}
      </div>
    </RecipeSessionProvider>
  )
}
