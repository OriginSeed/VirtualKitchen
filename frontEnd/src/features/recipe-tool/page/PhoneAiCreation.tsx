import { useState } from 'react'
import type { RecipeAiTaskType } from '../../../types/recipeAiWorkflow'
import { workflowJobKey } from '../jobs/jobTracker'
import { useTrackedJob } from '../jobs/useJobTracker'
import { useRecipeSession } from '../session/sessionContext'
import RefineReviewDialog from '../editor/components/RefineReviewDialog'
import RecipeAiCreationModal from '../workflow/components/RecipeAiCreationModal'
import { useGeneratedProcessApplier } from '../workflow/useGeneratedProcessApplier'
import PhoneAiStatusBar from './PhoneAiStatusBar'
import './PhoneAiCreation.css'

/** Asks PhoneAiCreation to open AI Recipe Creation; a new `token` opens it again. */
export type PhoneAiRequest = { tasks?: RecipeAiTaskType[]; token: number }

type PhoneAiCreationProps = {
  recipeId: number
  /** Open AI Recipe Creation right away (a recipe just created with "Describe it for AI"). */
  openOnStart: boolean
  /** Opened from the phone AI menu (Recipe Process or Edit steps). */
  request?: PhoneAiRequest | null
  /** Opens the recipe's visuals (the status bar's button while only a visuals job runs). */
  onOpenVisuals: () => void
  onMainProcessChanged: (mainProcessId: number) => void
}

/**
 * AI Recipe Creation where the editor isn't available (phones): the same workflow as the editor's, reviewed as
 * the Recipe Process list instead of the canvas. It loads the generated draft into the recipe, opens the approval
 * card when the draft is ready, and keeps a status bar on the page while AI works. Approving runs visuals and
 * narration exactly as on a computer. Opened from "Describe it for AI", the phone AI menu (PhoneAiMenu) or the
 * status bar. Mount it only while the editor is not mounted (one applier per recipe).
 */
export default function PhoneAiCreation({ recipeId, openOnStart, request, onOpenVisuals, onMainProcessChanged }: PhoneAiCreationProps) {
  const session = useRecipeSession()
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  const [open, setOpen] = useState(openOnStart)
  const [initialTasks, setInitialTasks] = useState<RecipeAiTaskType[] | undefined>(undefined)

  const openAi = (tasks?: RecipeAiTaskType[]) => {
    setInitialTasks(tasks)
    setOpen(true)
  }

  // A request from the AI menu.
  const [handledToken, setHandledToken] = useState<number | null>(null)
  if (request && request.token !== handledToken) {
    setHandledToken(request.token)
    openAi(request.tasks)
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
    openAi()
  }

  const processes = session?.getProcesses() ?? []
  const main = processes.find((process) => process.type === 'MAIN')

  return (
    <>
      {!open && <PhoneAiStatusBar recipeId={recipeId} onOpenAi={() => openAi()} onOpenVisuals={onOpenVisuals} />}

      {open && (
        <RecipeAiCreationModal
          recipeId={recipeId}
          onClose={() => setOpen(false)}
          willReplaceMain={main != null && main.nodes.length > 0}
          initialTasks={initialTasks}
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
