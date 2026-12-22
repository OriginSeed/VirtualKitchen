import { useEffect, useRef, useState } from 'react'
import type { RecipeAiTaskType } from '../../../types/recipeAiWorkflow'
import { isWorkflowOpen, workflowJobKey } from '../jobs/jobTracker'
import { useTrackedJob } from '../jobs/useJobTracker'
import { useRecipeSession } from '../session/sessionContext'
import { draftKeys, writeDraft } from '../../../shared/drafts/draftStore'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../../shared/errors'
import RefineReviewDialog from '../editor/components/RefineReviewDialog'
import AiFlowDialog, { type AiFlowTab } from '../editor/components/AiFlowDialog'
import RecipeAiCreationModal from '../workflow/components/RecipeAiCreationModal'
import { useGeneratedProcessApplier } from '../workflow/useGeneratedProcessApplier'
import { useAiProcessEdit } from '../workflow/useAiProcessEdit'
import PhoneAiStatusBar from './PhoneAiStatusBar'
import './PhoneAiCreation.css'

/**
 * Asks PhoneAiCreation to open AI Recipe Creation (`tasks` pre-ticked), or with `flow` the "Create or edit flow with
 * AI" dialog; a new `token` opens it again.
 */
export type PhoneAiRequest = { tasks?: RecipeAiTaskType[]; flow?: boolean; token: number }

type PhoneAiCreationProps = {
  recipeId: number
  /** Open AI Recipe Creation right away (a recipe just created with "Describe it for AI"). */
  openOnStart: boolean
  /** Opened from the phone AI menu (Recipe Process or Edit steps). */
  request?: PhoneAiRequest | null
  /** Opens the recipe's visuals (the status bar's button while only a visuals job runs). */
  onOpenVisuals: () => void
  onMainProcessChanged: (mainProcessId: number) => void
  /** Improvements picked in the recipe assistant: run as an AI edit of the main process; a new `token` runs again. */
  aiEditRequest?: { instruction: string; token: number } | null
  /** The request with this token is being handled here. */
  onAiEditTaken?: (token: number) => void
  /** The assistant's improvements were reviewed and applied. */
  onAiEditApplied?: () => void
}

/**
 * AI Recipe Creation where the editor isn't available (phones): the same workflow as the editor's, reviewed as
 * the Recipe Process list instead of the canvas. It loads the generated draft into the recipe, opens the approval
 * card when the draft is ready, and keeps a status bar on the page while AI works. Approving runs visuals and
 * narration exactly as on a computer. Also hosts the editor's "Create or edit flow with AI" dialog (AiFlowDialog), whose
 * "Edit current flow" tab changes the main process. Opened from "Describe it for AI", the phone AI menu (PhoneAiMenu)
 * or the status bar. Mount it only while the editor is not mounted (one applier per recipe).
 */
export default function PhoneAiCreation({
  recipeId, openOnStart, request, onOpenVisuals, onMainProcessChanged, aiEditRequest = null, onAiEditTaken, onAiEditApplied,
}: PhoneAiCreationProps) {
  const session = useRecipeSession()
  const { notifyError } = useNotifications()
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  const [open, setOpen] = useState(openOnStart)
  const [initialTasks, setInitialTasks] = useState<RecipeAiTaskType[] | undefined>(undefined)
  const [flowTab, setFlowTab] = useState<AiFlowTab | null>(null)

  const processes = session?.getProcesses() ?? []
  const main = processes.find((process) => process.type === 'MAIN') ?? null
  const aiEdit = useAiProcessEdit(recipeId, main)

  const openAi = (tasks?: RecipeAiTaskType[]) => {
    setInitialTasks(tasks)
    setOpen(true)
  }

  // A request from the AI menu.
  const [handledToken, setHandledToken] = useState<number | null>(null)
  if (request && request.token !== handledToken) {
    setHandledToken(request.token)
    if (request.flow) {
      // Opens on whatever is in progress; otherwise on editing when there are steps to edit.
      const editing = aiEdit.pendingEditJobId != null || aiEdit.runningMode === 'EDIT'
      const creating = aiEdit.generating || (workflow != null && isWorkflowOpen(workflow))
      setFlowTab(editing || (!creating && aiEdit.editTargetName) ? 'edit' : 'create')
    } else {
      openAi(request.tasks)
    }
  }

  // Improvements picked in the recipe assistant, like the editor's own handling (RecipeEditorView): the dialog opens
  // with the instruction already typed and runs it, so if it can't start the user can run it from there later.
  const [queuedAiEdit, setQueuedAiEdit] = useState<{ instruction: string; token: number } | null>(null)
  if (aiEditRequest && aiEditRequest.token !== queuedAiEdit?.token && session && !session.loading) {
    writeDraft(draftKeys.aiEdit(recipeId), aiEditRequest.instruction)
    setQueuedAiEdit({ instruction: aiEditRequest.instruction, token: aiEditRequest.token })
    setOpen(false)
    setFlowTab('edit')
  }
  const startedAiEditTokenRef = useRef<number | null>(null)
  const assistantEditRef = useRef(false)
  const { runEdit, generating } = aiEdit
  const hasSteps = main != null && main.nodes.length > 0
  useEffect(() => {
    if (!queuedAiEdit || startedAiEditTokenRef.current === queuedAiEdit.token) return
    startedAiEditTokenRef.current = queuedAiEdit.token
    onAiEditTaken?.(queuedAiEdit.token)
    if (generating || !hasSteps) {
      notifyError(generating
        ? 'Another AI change is still running. Run the improvements from this dialog once it has finished.'
        : 'This recipe has no steps to improve yet.')
      return
    }
    assistantEditRef.current = true
    // Started after this commit, like a click would: runEdit updates state as it starts the job.
    queueMicrotask(() => {
      runEdit(queuedAiEdit.instruction, {}).catch((error) => {
        assistantEditRef.current = false
        notifyError(errorMessage(error, 'Unable to reach the AI right now.'))
      })
    })
  }, [queuedAiEdit, generating, hasSteps, runEdit, notifyError, onAiEditTaken])

  // A finished AI edit is never applied unseen: its review opens by itself, also when coming back to the recipe.
  const [openedForEditJobId, setOpenedForEditJobId] = useState<string | null>(null)
  if (aiEdit.pendingEditJobId && aiEdit.pendingEditJobId !== openedForEditJobId) {
    setOpenedForEditJobId(aiEdit.pendingEditJobId)
    setFlowTab('edit')
  }

  const { pendingRefine, applyRefine, keepOwnFlow } = useGeneratedProcessApplier({
    recipeId,
    enabled: true,
    onApplied: ({ mainProcessId, createdMain }) => {
      if (createdMain) onMainProcessChanged(mainProcessId)
    },
  })

  // A draft waiting for review opens the approval card by itself — once per workflow, also when coming back later.
  const awaitingReviewId = workflow?.status === 'WAITING_FOR_APPROVAL' && workflow.selectedTasks.includes('PROCESS') && workflow.generationApplied
    ? workflow.workflowId : null
  const [openedReviewFor, setOpenedReviewFor] = useState<string | null>(null)
  if (awaitingReviewId && awaitingReviewId !== openedReviewFor) {
    setOpenedReviewFor(awaitingReviewId)
    // Already on show in the combined dialog's "Override with new flow" tab.
    if (flowTab !== 'create') openAi()
  }

  return (
    <>
      {!open && !flowTab && <PhoneAiStatusBar recipeId={recipeId} onOpenAi={() => openAi()} onOpenVisuals={onOpenVisuals} />}

      {open && (
        <RecipeAiCreationModal
          recipeId={recipeId}
          onClose={() => setOpen(false)}
          willReplaceMain={main != null && main.nodes.length > 0}
          initialTasks={initialTasks}
        />
      )}

      {flowTab && !open && (
        <AiFlowDialog
          recipeId={recipeId}
          tab={flowTab}
          onTabChange={setFlowTab}
          onClose={() => setFlowTab(null)}
          willReplaceMain={main != null && main.nodes.length > 0}
          edit={{
            onEdit: aiEdit.runEdit,
            isGenerating: aiEdit.generating,
            runningMode: aiEdit.runningMode,
            progress: aiEdit.progress,
            jobError: aiEdit.error,
            editTargetName: aiEdit.editTargetName,
            selectedStepLabel: null,
            pendingEdit: aiEdit.pendingReview,
            onApplyEdit: () => {
              if (!aiEdit.applyEdit()) return
              setFlowTab(null)
              if (assistantEditRef.current) {
                assistantEditRef.current = false
                onAiEditApplied?.()
              }
            },
            onDiscardEdit: () => {
              assistantEditRef.current = false
              aiEdit.discardEdit()
            },
            draftKey: draftKeys.aiEdit(recipeId),
          }}
        />
      )}

      {pendingRefine && (
        <RefineReviewDialog
          result={pendingRefine.result}
          currentStepCount={processes.reduce((count, process) => count + process.nodes.filter((node) => node.kind === 'STEP').length, 0)}
          onApply={() => applyRefine(pendingRefine.jobId)}
          onKeep={() => keepOwnFlow(pendingRefine.jobId)}
        />
      )}
    </>
  )
}
