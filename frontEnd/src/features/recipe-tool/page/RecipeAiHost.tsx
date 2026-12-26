import { useCallback, useEffect, useRef, useState } from 'react'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../../shared/errors'
import { useRecipeSession } from '../session/sessionContext'
import { useAiProcessEdit } from '../workflow/useAiProcessEdit'
import { useGeneratedProcessApplier } from '../workflow/useGeneratedProcessApplier'
import AiChangesReview from './AiChangesReview'
import './MakingRecipeCard.css'

/** Steps AI has just written or changed, for the editor to show; a new `token` shows them again. */
export type AiStepsChanged = { processId: number; nodeIds: string[]; token: number }

type RecipeAiHostProps = {
  recipeId: number
  onMainProcessChanged: (mainProcessId: number) => void
  /** Changes picked in Ask AI: AI works out the exact edits, which are checked here first. A new `token` runs again. */
  aiEditRequest: { instruction: string; token: number } | null
  onAiEditApplied: () => void
  onStepsChanged: (changed: AiStepsChanged) => void
  /** Opens Ask AI (the AI asked for more detail). */
  onAskAi: () => void
  /** Offer Undo here: the step editors have their own. */
  offerUndo: boolean
}

/**
 * The one place a recipe's AI results land, whichever view is open and on any screen size: steps AI wrote are put into
 * the recipe, and changes from Ask AI are prepared, checked by the user and then made. A strip under the header says
 * what is happening. Progress of a whole recipe is shown by MakingRecipeCard.
 */
export default function RecipeAiHost({
  recipeId, onMainProcessChanged, aiEditRequest, onAiEditApplied, onStepsChanged, onAskAi, offerUndo,
}: RecipeAiHostProps) {
  const session = useRecipeSession()
  const { notifySuccess, notifyError } = useNotifications()
  const main = session?.getProcesses().find((process) => process.type === 'MAIN') ?? null
  const edit = useAiProcessEdit(recipeId, main)
  const [applied, setApplied] = useState<string | null>(null)
  if (applied && !offerUndo) setApplied(null)

  useGeneratedProcessApplier({
    recipeId,
    onApplied: ({ mainProcessId, createdMain, replacedSteps }) => {
      if (createdMain) onMainProcessChanged(mainProcessId)
      onStepsChanged({ processId: mainProcessId, nodeIds: [], token: Date.now() })
      if (replacedSteps) setApplied('AI wrote new steps for this recipe.')
    },
  })

  // --- changes from Ask AI ---

  const [startError, setStartError] = useState<string | null>(null)
  const startedToken = useRef<number | null>(null)
  const { runEdit, generating } = edit
  const instruction = aiEditRequest?.instruction ?? null
  const prepare = useCallback((text: string) => {
    setStartError(null)
    runEdit(text).catch((error) => setStartError(errorMessage(error, 'Unable to reach the AI right now.')))
  }, [runEdit])

  const sessionReady = Boolean(session && !session.loading)
  const hasSteps = main !== null && main.nodes.length > 0
  useEffect(() => {
    if (!aiEditRequest || !sessionReady || startedToken.current === aiEditRequest.token) return
    startedToken.current = aiEditRequest.token
    if (generating || !hasSteps) {
      notifyError(generating
        ? 'AI is still working on this recipe. Try again once it has finished.'
        : 'This recipe has no steps to change yet.')
      return
    }
    // After this commit, like a click would: preparing updates state as it starts.
    queueMicrotask(() => prepare(aiEditRequest.instruction))
  }, [aiEditRequest, sessionReady, generating, hasSteps, prepare, notifyError])

  // Finished changes open by themselves once, also when coming back to the recipe; "Later" leaves them on the strip.
  const [reviewClosedFor, setReviewClosedFor] = useState<string | null>(null)
  const reviewing = edit.pendingEditJobId !== null && edit.pendingReview !== null && reviewClosedFor !== edit.pendingEditJobId

  const use = () => {
    const change = edit.applyEdit()
    if (!change) return
    onStepsChanged({ processId: change.processId, nodeIds: change.nodeIds, token: Date.now() })
    if (offerUndo) setApplied(change.summary)
    else notifySuccess(`${change.summary} You can undo it.`)
    if (aiEditRequest) onAiEditApplied()
  }

  const drop = () => {
    const needsDetail = Boolean(edit.pendingReview?.clarification)
    edit.discardEdit()
    if (needsDetail) onAskAi()
  }

  const failure = startError ?? edit.failure
  const strip = edit.runningMode === 'EDIT'
    ? <div className="ai-changes-strip" role="status"><span>✨ AI is working out the changes… {edit.progressPercent}%</span></div>
    : edit.pendingEditJobId && !reviewing
      ? (
        <div className="ai-changes-strip" role="status">
          <span>✨ Changes are ready for you to check.</span>
          <button type="button" className="vk-btn vk-btn-primary vk-btn-sm" onClick={() => setReviewClosedFor(null)}>Look at them</button>
        </div>
      )
      : failure
        ? (
          <div className="ai-changes-strip is-failed" role="alert">
            <span>The changes couldn’t be worked out. {failure}</span>
            {instruction && <button type="button" className="vk-btn vk-btn-primary vk-btn-sm" onClick={() => prepare(instruction)}>Try again</button>}
            <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={() => { setStartError(null); edit.dismissFailure() }}>Close</button>
          </div>
        )
        : applied && session?.canUndo
          ? (
            <div className="ai-changes-strip is-done" role="status">
              <span>✓ {applied}</span>
              <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" onClick={() => { session.undo(); setApplied(null) }}>Undo</button>
              <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={() => setApplied(null)}>Close</button>
            </div>
          )
          : null

  return (
    <>
      {strip}
      {reviewing && edit.pendingReview && (
        <AiChangesReview changes={edit.pendingReview} onUse={use} onDrop={drop} onLater={() => setReviewClosedFor(edit.pendingEditJobId)} />
      )}
    </>
  )
}
