import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { RecipeProcessGenerationApi } from '../../../api'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { clearDraft, draftKeys } from '../../../shared/drafts/draftStore'
import { convertGeneratedResultToProcesses } from '../editor/adapters/recipeProcessGenerationConverter'
import { generationJobKey, workflowJobKey } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { getPreparationFlows, getPreparationProcess } from '../model/preparationFlows'
import { useRecipeSession } from '../session/sessionContext'

type GeneratedProcessApplierOptions = {
  recipeId: number
  /**
   * Only one applier may run per recipe (each remembers the jobs it applied): the editor's while it is mounted,
   * otherwise the Recipe Tool page's (phones, where the editor never mounts).
   */
  enabled: boolean
  /** The result is in the session; `createdMain` when the recipe had no MAIN process before. */
  onApplied?: (applied: { mainProcessId: number; createdMain: boolean }) => void
}

/**
 * Loads a completed AI generation into the in-memory recipe session as one undoable operation — no canvas needed,
 * so AI Recipe Creation also works on phones. The recipe as it was is recorded first, so Undo brings it back
 * (including removing the generated subprocesses). Autosave then persists the result like any other edit (the
 * session creates the still-pending generated processes for real). Replaces the recipe's existing MAIN content in
 * place (same real id) rather than adding a second MAIN. Also covers a job that finished while the user was away
 * (rediscovered on load).
 *
 * A refinement (REFINE) replaces the cook's own flow only once they choose to (`pendingRefine` → `applyRefine` or
 * `keepOwnFlow`). An EDIT request answered with a whole new flow is refused, never applied.
 */
export function useGeneratedProcessApplier({ recipeId, enabled, onApplied }: GeneratedProcessApplierOptions) {
  const { notifyError, notifySuccess } = useNotifications()
  const session = useRecipeSession()
  const jobTracker = useJobTracker()
  const generationJob = useTrackedJob(generationJobKey(recipeId))
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  const existingMain = useMemo(
    () => session?.getProcesses().find((process) => process.type === 'MAIN') ?? null,
    [session],
  )
  const onAppliedRef = useRef(onApplied)
  useEffect(() => {
    onAppliedRef.current = onApplied
  })

  const appliedGenerationJobIdsRef = useRef(new Set<string>())
  // A refined flow replaces the cook's own only once they have reviewed it and chosen to apply it.
  const [approvedRefineJobId, setApprovedRefineJobId] = useState<string | null>(null)
  const [keptRefineJobId, setKeptRefineJobId] = useState<string | null>(null)

  useEffect(() => {
    if (!enabled || !session || session.loading || !generationJob) return
    const { job } = generationJob
    // An edit result waits for the user's review instead (the editor's AI edit review).
    if (job.status !== 'COMPLETED' || !job.result || job.result.mode === 'EDIT' || job.mode === 'EDIT') return
    // An edit request answered with a whole new flow is refused by the effect below, never applied.
    if (generationJob.requestedMode === 'EDIT' || appliedGenerationJobIdsRef.current.has(job.jobId)) return
    const refining = job.result.mode === 'REFINE' || job.mode === 'REFINE'
    if (refining && approvedRefineJobId !== job.jobId) return
    appliedGenerationJobIdsRef.current.add(job.jobId)

    const { processes: generated, mainProcessId, problems } = convertGeneratedResultToProcesses(
      recipeId, job.result, existingMain, session.getProcesses().map((process) => process.id),
      getPreparationProcess(session.getProcesses()))
    // Never load a result whose references don't resolve: dropping them would look like a success
    // while silently losing which prepared component a step uses.
    if (problems.length > 0) {
      console.error('Generated recipe has unresolved references:', problems)
      jobTracker.dismiss(generationJobKey(recipeId))
      notifyError(`The generated recipe is inconsistent (${problems[0]}${problems.length > 1 ? ` and ${problems.length - 1} more` : ''}), so nothing was changed. Please try again.`)
      return
    }

    session.recordHistory({ focusProcessId: mainProcessId })
    generated.forEach((process) => session.addProcess(process))
    // A refined flow is the whole recipe: a Preparation it no longer needs is removed with the rest of the old flow.
    const oldPreparation = getPreparationProcess(session.getProcesses())
    if (refining && oldPreparation && !generated.some((process) => process.id === oldPreparation.id)) {
      session.removeProcess(oldPreparation.id)
    }
    onAppliedRef.current?.({ mainProcessId, createdMain: !existingMain })

    jobTracker.dismiss(generationJobKey(recipeId))
    // Part of AI Recipe Creation: the process now waits for the user's review and approval (being
    // in the session — and autosaved — is not approval). The workflow is re-read once the backend
    // knows the result was loaded, which is what enables "Approve & Continue".
    const forWorkflow = workflow?.generationJobId === job.jobId
    RecipeProcessGenerationApi.markApplied(recipeId, job.jobId)
      .then(() => { if (forWorkflow) jobTracker.refresh(workflowJobKey(recipeId)) })
      .catch((error) => console.error('Unable to mark the generated recipe as applied:', error))
    const generatedPreparation = generated.find((process) => process.type === 'SUBPROCESS')
    const flowCount = generatedPreparation ? getPreparationFlows(generatedPreparation).length : 0
    const summary = flowCount > 0 ? ` Preparation with ${flowCount} flow${flowCount === 1 ? '' : 's'} + main process.` : ''
    if (refining) {
      notifySuccess(`Refined flow applied.${summary} Use Undo to go back to your version.${forWorkflow ? ' Approve it to continue.' : ''}`)
    } else if (forWorkflow) {
      // The recipe text did its job: the process exists now (in the session, autosaved, undoable).
      clearDraft(draftKeys.aiRecipeCreation(recipeId))
      notifySuccess(`Recipe process ready.${summary} Review it, then approve to continue. Use Undo to go back to your previous version.`)
    } else {
      notifySuccess(`AI recipe process ready.${summary} It's saved automatically. Use Undo to go back to your previous version.`)
    }
    // Accepted, but worth a look: e.g. a prepared component the main process never uses. (Repairs are
    // the backend's own corrections and are already reflected in the result.)
    const warnings = job.result.warnings ?? []
    if (warnings.length > 0) notifyError(warnings.join(' · '))
  }, [enabled, session, generationJob, recipeId, existingMain, jobTracker, notifySuccess, notifyError, workflow?.generationJobId, approvedRefineJobId])

  /** A finished refinement waiting for the cook's review (see RefineReviewDialog). */
  const pendingRefine = useMemo(() => {
    const job = generationJob?.job
    if (!enabled || !job || job.status !== 'COMPLETED' || !job.result) return null
    if (job.result.mode !== 'REFINE' && job.mode !== 'REFINE') return null
    if (approvedRefineJobId === job.jobId || keptRefineJobId === job.jobId) return null
    return { jobId: job.jobId, result: job.result }
  }, [enabled, generationJob, approvedRefineJobId, keptRefineJobId])

  /** Applies the reviewed refinement (the effect above then loads it). */
  const applyRefine = useCallback((jobId: string) => setApprovedRefineJobId(jobId), [])

  /** Keeps the cook's flow as it is; the workflow can still go on with it once approved. */
  const keepOwnFlow = useCallback((jobId: string) => {
    appliedGenerationJobIdsRef.current.add(jobId)
    setKeptRefineJobId(jobId)
    jobTracker.dismiss(generationJobKey(recipeId))
    const forWorkflow = workflow?.generationJobId === jobId
    RecipeProcessGenerationApi.markApplied(recipeId, jobId)
      .then(() => { if (forWorkflow) jobTracker.refresh(workflowJobKey(recipeId)) })
      .catch((error) => console.error('Unable to mark the refinement as handled:', error))
    notifySuccess(forWorkflow ? 'Kept your flow. Approve it to continue.' : 'Kept your flow.')
  }, [jobTracker, recipeId, workflow?.generationJobId, notifySuccess])

  // A backend without edit support ignores the mode and returns a whole new flow for an edit request:
  // that must never replace the user's process.
  useEffect(() => {
    const job = generationJob?.job
    if (!enabled || generationJob?.requestedMode !== 'EDIT' || !job || job.status !== 'COMPLETED' || !job.result) return
    if (job.result.mode === 'EDIT' || job.mode === 'EDIT') return
    jobTracker.dismiss(generationJobKey(recipeId))
    RecipeProcessGenerationApi.markApplied(recipeId, job.jobId).catch(() => {})
    notifyError('The server does not support AI editing yet, so nothing was changed.')
  }, [enabled, generationJob, jobTracker, recipeId, notifyError])

  return { pendingRefine, applyRefine, keepOwnFlow }
}
