import { useState } from 'react'
import { workflowJobKey } from '../jobs/jobTracker'
import { useTrackedJob } from '../jobs/useJobTracker'
import { useRecipeSession } from '../session/sessionContext'
import RefineReviewDialog from '../editor/components/RefineReviewDialog'
import RecipeAiCreationModal from '../workflow/components/RecipeAiCreationModal'
import { useGeneratedProcessApplier } from '../workflow/useGeneratedProcessApplier'
import './PhoneAiCreation.css'

type PhoneAiCreationProps = {
  recipeId: number
  /** Open AI Recipe Creation right away (a recipe just created with "Describe it for AI"). */
  openOnStart: boolean
  onMainProcessChanged: (mainProcessId: number) => void
}

/**
 * AI Recipe Creation where the editor isn't available (phones): the same workflow as the editor's, reviewed as
 * the Recipe Process list instead of the canvas. It loads the generated draft into the recipe, opens the approval
 * card when the draft is ready, and keeps a "review and approve" bar on the page while it waits. Approving runs
 * visuals and narration exactly as on a computer. Mount it only while the editor is not mounted (one applier per
 * recipe).
 */
export default function PhoneAiCreation({ recipeId, openOnStart, onMainProcessChanged }: PhoneAiCreationProps) {
  const session = useRecipeSession()
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  const [open, setOpen] = useState(openOnStart)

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
    setOpen(true)
  }

  const processes = session?.getProcesses() ?? []
  const main = processes.find((process) => process.type === 'MAIN')
  const waitingForApproval = workflow?.status === 'WAITING_FOR_APPROVAL'
  const generating = workflow?.status === 'CREATED' || workflow?.status === 'GENERATING_PROCESS'

  return (
    <>
      {!open && (waitingForApproval || generating) && (
        <div className={`phone-ai-bar${waitingForApproval ? ' is-ready' : ''}`} role="status">
          <span className="phone-ai-bar-text">
            {waitingForApproval
              ? <><strong>✨ AI draft ready.</strong> Check the steps below, then approve to add pictures and narration.</>
              : <><strong>✨ Writing your recipe…</strong> You can leave this page; it carries on.</>}
          </span>
          <button type="button" className="vk-btn vk-btn-primary vk-btn-sm" onClick={() => setOpen(true)}>
            {waitingForApproval ? 'Approve…' : 'Progress'}
          </button>
        </div>
      )}

      {open && (
        <RecipeAiCreationModal
          recipeId={recipeId}
          onClose={() => setOpen(false)}
          willReplaceMain={main != null && main.nodes.length > 0}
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
