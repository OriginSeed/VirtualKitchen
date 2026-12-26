import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import '../../../../styles/flow-ui.css'
import { ProcessApi, RecipeDetailApi } from '../../../../api'
import type { RecipeProcessBreadcrumbEntry } from '../../../../types/recipe'
import { useNotifications } from '../../../../shared/components/notifications/notificationContext'
import RecipeProcessEditor from './RecipeProcessEditor'
import RecipeProcessSidebar, { type ProcessIssueCounts } from './RecipeProcessSidebar'
import RecipeReadinessPanel from './RecipeReadinessPanel'
import { useRecipeSession } from '../../session/sessionContext'
import { useRecipeReadiness } from '../../session/useRecipeReadiness'
import type { ReadinessIssue } from '../../model/recipeReadiness'
import { mergePreparations, PREPARATION_NAME } from '../../model/mergePreparations'
import { getPreparationProcess } from '../../model/preparationFlows'
import { errorMessage } from '../../../../shared/errors'
import type { AiStepsChanged } from '../../page/RecipeAiHost'

/** How long the nodes an applied AI edit touched stay highlighted on the canvas. */
const EDIT_HIGHLIGHT_MS = 4000

type RecipeEditorViewProps = {
  recipeId: number
  /** Shown as the root of the editor's breadcrumb (Recipe / Process / Node). */
  recipeName?: string
  isOwner: boolean
  /** Bumped whenever the MAIN process is created/changes here, so RecipeToolPage's own recipe state (mainProcessId) stays in sync without a second fetch. */
  onMainProcessChanged: (mainProcessId: number) => void
  /** The recipe's default preparation guidance (null = the standard text), shown from the Preparation heading. */
  preparationNotes?: string | null
  onSavePreparationNotes?: (notes: string | null) => Promise<void>
  /** An issue to show, asked for from outside the editor (a check's "Show me"); a new token repeats it. */
  issueFocusRequest?: { issue: ReadinessIssue; token: number } | null
  /** A step to open (from the Recipe Process page): its process is shown with the step selected and centred. */
  stepFocusRequest?: { processId: number; nodeId: string; token: number } | null
  /** Steps AI has just written or changed: their process is shown with them highlighted for a moment. */
  aiStepsChanged?: AiStepsChanged | null
  /** Opens Ask AI, offered while the recipe has no steps. */
  onAskAi?: () => void
}

/**
 * The Recipe Tool's "Recipe Editor" tab: a process list (MAIN pinned above
 * SUBPROCESSes) alongside the actual Recipe Process canvas for whichever
 * process is selected — all inside one tab, no route change on selection or
 * on opening a subprocess. Every process's data comes from the shared
 * RecipeSessionContext (loaded once by RecipeToolPage) rather than a fetch
 * of its own — "selected process" here is purely a *view* concern (which
 * already-loaded process the canvas currently displays), not a data-loading
 * concern, which is why RecipeProcessEditor/RecipeProcessCanvas below is never
 * remounted (no `key`) when the selection changes: switching processes is
 * navigation within one recipe editing session, not opening a new flow.
 */
export default function RecipeEditorView({
  recipeId, recipeName, isOwner, onMainProcessChanged, preparationNotes = null, onSavePreparationNotes, issueFocusRequest = null, stepFocusRequest = null,
  aiStepsChanged = null, onAskAi,
}: RecipeEditorViewProps) {
  const { notifyError, notifySuccess } = useNotifications()
  const session = useRecipeSession()
  const processes = useMemo(() => session?.getProcesses() ?? [], [session])
  const [selectedProcessId, setSelectedProcessId] = useState<number | null>(null)
  const [ancestorTrail, setAncestorTrail] = useState<RecipeProcessBreadcrumbEntry[]>([])
  const [creatingMainProcess, setCreatingMainProcess] = useState(false)
  const [canvasSelectedNodeId, setCanvasSelectedNodeId] = useState<string | null>(null)
  // A node the canvas should select (a readiness issue the user opened), and when the readiness list should open by itself.
  const [focusNodeRequest, setFocusNodeRequest] = useState<{ nodeId: string; token: number } | null>(null)
  const [readinessOpenToken, setReadinessOpenToken] = useState<number | undefined>(undefined)
  const readiness = useRecipeReadiness()
  const issueCounts = useMemo(() => {
    const counts = new Map<number, ProcessIssueCounts>()
    readiness?.issues.forEach((issue) => {
      if (issue.processId == null) return
      const entry = counts.get(issue.processId) ?? { blockers: 0, warnings: 0 }
      if (issue.severity === 'BLOCKER') entry.blockers += 1
      else entry.warnings += 1
      counts.set(issue.processId, entry)
    })
    return counts
  }, [readiness])
  const [highlightedNodeIds, setHighlightedNodeIds] = useState<ReadonlySet<string> | undefined>(undefined)
  useEffect(() => {
    if (!highlightedNodeIds) return undefined
    const timer = window.setTimeout(() => setHighlightedNodeIds(undefined), EDIT_HIGHLIGHT_MS)
    return () => window.clearTimeout(timer)
  }, [highlightedNodeIds])

  // Defaults the selection to MAIN (or the first process) once the session has loaded, and keeps
  // it pinned to whatever's currently selected otherwise — including across every later session
  // mutation (edits, saves), since this only actually changes state when the current selection no
  // longer resolves: a save gave a pending process its real id (follow it), or it's gone (an undo
  // removed it — fall back to MAIN). Adjusted while rendering, like the focus request below.
  if (session && !session.loading) {
    const resolveSelection = (current: number | null) => {
      if (current != null && session.getProcess(current)) return current
      if (current != null && session.getProcess(session.resolveProcessId(current))) return session.resolveProcessId(current)
      const list = session.getProcesses()
      const main = list.find((process) => process.type === 'MAIN')
      return main ? main.id : (list[0]?.id ?? null)
    }
    const resolvedSelection = resolveSelection(selectedProcessId)
    if (resolvedSelection !== selectedProcessId) setSelectedProcessId(resolvedSelection)
  }

  // Undo/redo of a change made in another process brings that process into view — adjusted while
  // rendering (not in an effect), so the canvas never renders a frame for a process the undo removed.
  const focusRequest = session?.focusRequest ?? null
  const [handledFocusToken, setHandledFocusToken] = useState<number | null>(null)
  if (focusRequest && focusRequest.token !== handledFocusToken) {
    setHandledFocusToken(focusRequest.token)
    if (focusRequest.processId !== selectedProcessId && session?.getProcess(focusRequest.processId)) {
      setAncestorTrail([])
      setSelectedProcessId(focusRequest.processId)
    }
  }

  const handleCreateMainProcess = useCallback(async () => {
    if (!session) return
    setCreatingMainProcess(true)
    try {
      const created = await RecipeDetailApi.createMainProcess(recipeId)
      session.recordHistory({ focusProcessId: selectedProcessId })
      session.addProcess(created, { persisted: true })
      setSelectedProcessId(created.id)
      onMainProcessChanged(created.id)
      notifySuccess('Main steps created')
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to create the main process'))
    } finally {
      setCreatingMainProcess(false)
    }
  }, [recipeId, session, selectedProcessId, onMainProcessChanged, notifySuccess, notifyError])

  /** Opens the recipe's one Preparation, creating it first when the recipe has none yet. */
  const [creatingPreparation, setCreatingPreparation] = useState(false)
  const handleOpenPreparation = useCallback(async () => {
    if (!session) return
    const existing = getPreparationProcess(session.getProcesses())
    if (existing) {
      setAncestorTrail([])
      setSelectedProcessId(existing.id)
      return
    }
    setCreatingPreparation(true)
    try {
      const created = await ProcessApi.create(recipeId, { type: 'SUBPROCESS', name: PREPARATION_NAME })
      // Undoable like any edit: undo removes it from the session and autosave deletes it again.
      session.recordHistory({ focusProcessId: selectedProcessId })
      session.addProcess(created, { persisted: true })
      setAncestorTrail([])
      setSelectedProcessId(created.id)
      notifySuccess('Preparation added. Each flow you build there makes one named component for the main process.')
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to add the Preparation'))
    } finally {
      setCreatingPreparation(false)
    }
  }, [recipeId, session, selectedProcessId, notifySuccess, notifyError])

  /**
   * Recipes saved before the single Preparation may have several preparation processes: the owner's editor folds
   * them into one as soon as the recipe opens — one undoable edit, saved by autosave (mergePreparations.ts).
   */
  const mergeCheckedRef = useRef(false)
  const sessionLoading = session?.loading ?? true
  useEffect(() => {
    if (!session || sessionLoading || mergeCheckedRef.current) return
    mergeCheckedRef.current = true
    if (!isOwner || !session.canEdit) return
    const merge = mergePreparations(session.getProcesses())
    if (!merge) return
    session.recordHistory({ focusProcessId: merge.preparation.id })
    session.addProcess(merge.preparation)
    merge.changed.forEach((process) => session.addProcess(process))
    merge.removedIds.forEach((id) => session.removeProcess(id))
    notifySuccess(`Combined ${merge.removedIds.length + 1} preparations into one Preparation, each kept as its own flow. Use Undo to restore them.`
      + (merge.droppedReferences > 0 ? ` ${merge.droppedReferences} use${merge.droppedReferences === 1 ? '' : 's'} between preparations were removed.` : ''))
  }, [session, sessionLoading, isOwner, notifySuccess])

  /** Renames the main process as one undoable edit (a Preparation flow is named by its last step instead). */
  const handleRenameProcess = useCallback((processId: number, name: string) => {
    if (!session) return
    session.recordHistory({ focusProcessId: processId })
    session.updateProcess(processId, { name })
  }, [session])

  /** Opens the process an issue is about and selects its step (when it names one). */
  /** Shows a process with one of its nodes selected and centred (a readiness issue, a step picked elsewhere). */
  const focusNode = useCallback((requestedProcessId: number, nodeId: string | null) => {
    if (!session) return
    const processId = session.getProcess(requestedProcessId) ? requestedProcessId : session.resolveProcessId(requestedProcessId)
    if (!session.getProcess(processId)) return
    setAncestorTrail([])
    setSelectedProcessId(processId)
    if (nodeId) {
      setFocusNodeRequest({ nodeId, token: Date.now() })
      setHighlightedNodeIds(new Set([nodeId]))
    }
  }, [session])

  const handleNavigateToIssue = useCallback((issue: ReadinessIssue) => {
    if (issue.processId != null) focusNode(issue.processId, issue.nodeId)
  }, [focusNode])

  const handleSelectFromSidebar = useCallback((processId: number) => {
    setAncestorTrail([])
    setSelectedProcessId(processId)
  }, [])

  const handleNavigateToList = useCallback(() => {
    setAncestorTrail([])
    setSelectedProcessId((current) => {
      const main = processes.find((process) => process.type === 'MAIN')
      return main ? main.id : current
    })
  }, [processes])

  const handleNavigateToAncestor = useCallback((index: number) => {
    setAncestorTrail((trail) => {
      const target = trail[index]
      if (target) setSelectedProcessId(session ? session.resolveProcessId(target.processId) : target.processId)
      return trail.slice(0, index)
    })
  }, [session])

  /** Opens a used prepared component: the Preparation, on the step that makes it when there is one. */
  const handleOpenSubprocess = useCallback((subprocessId: number, currentProcessName: string, stepId?: string) => {
    setSelectedProcessId((current) => {
      if (current != null) {
        setAncestorTrail((trail) => [...trail, { processId: current, name: currentProcessName }])
      }
      return subprocessId
    })
    if (stepId) {
      setFocusNodeRequest({ nodeId: stepId, token: Date.now() })
      setHighlightedNodeIds(new Set([stepId]))
    }
  }, [])

  // An issue asked for from outside (a check's "Show me"): open it, and the readiness list with it.
  const [handledIssueToken, setHandledIssueToken] = useState<number | null>(null)
  if (issueFocusRequest && issueFocusRequest.token !== handledIssueToken && session && !session.loading) {
    setHandledIssueToken(issueFocusRequest.token)
    setReadinessOpenToken(issueFocusRequest.token)
    handleNavigateToIssue(issueFocusRequest.issue)
  }
  const [handledStepToken, setHandledStepToken] = useState<number | null>(null)
  if (stepFocusRequest && stepFocusRequest.token !== handledStepToken && session && !session.loading) {
    setHandledStepToken(stepFocusRequest.token)
    focusNode(stepFocusRequest.processId, stepFocusRequest.nodeId)
  }
  const [handledAiToken, setHandledAiToken] = useState<number | null>(null)
  if (aiStepsChanged && aiStepsChanged.token !== handledAiToken && session && !session.loading) {
    setHandledAiToken(aiStepsChanged.token)
    setAncestorTrail([])
    setSelectedProcessId(aiStepsChanged.processId)
    if (aiStepsChanged.nodeIds.length > 0) setHighlightedNodeIds(new Set(aiStepsChanged.nodeIds))
  }
  // The canvas has selected the requested node: nothing left to ask for (and switching back later won't reselect it).
  if (focusNodeRequest && canvasSelectedNodeId === focusNodeRequest.nodeId) setFocusNodeRequest(null)

  if (!session || session.loading) {
    return (
      <div className="flex h-full w-full items-center justify-center" style={{ color: 'var(--flow-text-muted)' }}>
        Loading processes…
      </div>
    )
  }

  if (session.loadError) {
    return (
      <div className="flex h-full w-full flex-col items-center justify-center gap-3 p-4 text-center" role="alert" style={{ color: 'var(--flow-danger)' }}>
        <span>{session.loadError}</span>
        {/* The session loads once per page; reloading the page is the reliable retry. */}
        <button type="button" className="vk-btn vk-btn-secondary" onClick={() => window.location.reload()}>Try again</button>
      </div>
    )
  }

  // Inside the canvas, the sidebar also gets the canvas's "+ Add" actions and collapse (ProcessSidebarActionsContext).
  const processListSidebar = (
    <RecipeProcessSidebar
      processes={processes}
      selectedProcessId={selectedProcessId}
      isOwner={isOwner}
      onSelect={handleSelectFromSidebar}
      onCreateMainProcess={() => void handleCreateMainProcess()}
      creatingMainProcess={creatingMainProcess}
      onOpenPreparation={isOwner && session.canEdit ? () => void handleOpenPreparation() : undefined}
      creatingPreparation={creatingPreparation}
      onRenameProcess={isOwner && session.canEdit ? handleRenameProcess : undefined}
      issueCounts={issueCounts}
      preparationNotes={preparationNotes}
      onSavePreparationNotes={isOwner ? onSavePreparationNotes : undefined}
      readinessPanel={readiness && <RecipeReadinessPanel readiness={readiness} onNavigate={handleNavigateToIssue} openToken={readinessOpenToken} />}
    />
  )

  // Normally RecipeProcessEditor/RecipeProcessCanvas hosts the process list itself (as `sidebarHeader`, split
  // 50/50 with Tool Options in one combined column — see RecipeProcessCanvas.tsx). Without a process to
  // open yet, there's no RecipeProcessCanvas to host it in, so this is the one place the list still needs
  // its own column.
  if (selectedProcessId == null) {
    return (
      <div className="flex h-full w-full">
        <div style={{ width: 'min(260px, 45%)', flexShrink: 0, borderRight: '1px solid var(--flow-border)', overflow: 'hidden' }}>
          {processListSidebar}
        </div>
        <div className="flex min-w-0 flex-1 flex-col items-center justify-center gap-3" style={{ color: 'var(--flow-text-muted)', fontSize: 13 }}>
          <div>{isOwner ? 'Create a main process to get started.' : 'This recipe has no processes yet.'}</div>
          {isOwner && onAskAi && (
            <button type="button" className="vk-btn vk-btn-primary" onClick={onAskAi}>✨ Ask AI to write the steps</button>
          )}
        </div>
      </div>
    )
  }

  return (
    <>{/* Not keyed by the selection: switching processes is navigation within one editing session —
          the canvas content itself remounts per process, the panel layout around it stays. */}
      <RecipeProcessEditor
        recipeId={recipeId}
        processId={selectedProcessId}
        breadcrumbAncestors={ancestorTrail}
        onNavigateToList={handleNavigateToList}
        onNavigateToAncestor={handleNavigateToAncestor}
        onOpenSubprocess={handleOpenSubprocess}
        recipeName={recipeName}
        onAskAi={isOwner ? onAskAi : undefined}
        sidebarHeader={processListSidebar}
        onSelectedNodeChange={setCanvasSelectedNodeId}
        highlightedNodeIds={highlightedNodeIds}
        focusNodeRequest={focusNodeRequest}
      />
    </>
  )
}
