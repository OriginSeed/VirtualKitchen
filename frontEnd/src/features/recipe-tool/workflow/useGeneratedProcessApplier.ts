import { useEffect, useMemo, useRef } from 'react'
import { RecipeProcessGenerationApi } from '../../../api'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { convertGeneratedResultToProcesses } from '../editor/adapters/recipeProcessGenerationConverter'
import { generationJobKey, workflowJobKey } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { getPreparationProcess } from '../model/preparationFlows'
import { useRecipeSession } from '../session/sessionContext'

type GeneratedProcessApplierOptions = {
  recipeId: number
  /**
   * The result is in the session; `createdMain` when the recipe had no MAIN process before, `replacedSteps` when it
   * already had steps.
   */
  onApplied?: (applied: { mainProcessId: number; createdMain: boolean; replacedSteps: boolean }) => void
}

/**
 * Loads a completed AI generation into the in-memory recipe session as one undoable operation — no canvas needed,
 * so AI Recipe Creation also works on phones. The recipe as it was is recorded first, so Undo brings it back
 * (including removing the generated subprocesses). Autosave then persists the result like any other edit (the
 * session creates the still-pending generated processes for real). Replaces the recipe's existing MAIN content in
 * place (same real id) rather than adding a second MAIN. Also covers a job that finished while the user was away
 * (rediscovered on load). Mount it once per recipe page: each instance remembers the jobs it applied.
 *
 * An EDIT request answered with a whole new flow is refused, never applied.
 */
export function useGeneratedProcessApplier({ recipeId, onApplied }: GeneratedProcessApplierOptions) {
  const { notifyError } = useNotifications()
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

  useEffect(() => {
    if (!session || session.loading || !generationJob) return
    const { job } = generationJob
    // An edit result waits for the user's review instead (useAiProcessEdit).
    if (job.status !== 'COMPLETED' || !job.result || job.result.mode === 'EDIT' || job.mode === 'EDIT') return
    // An edit request answered with a whole new flow is refused by the effect below, never applied.
    if (generationJob.requestedMode === 'EDIT' || appliedGenerationJobIdsRef.current.has(job.jobId)) return
    // Refining the cook's own steps is no longer offered: such a result, left from before, is never put over them.
    if (job.result.mode === 'REFINE' || job.mode === 'REFINE') return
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

    const replacedSteps = session.getProcesses().some((process) => process.nodes.some((node) => node.kind === 'STEP'))
    session.recordHistory({ focusProcessId: mainProcessId })
    generated.forEach((process) => session.addProcess(process))
    // The new flow is the whole recipe: a Preparation it doesn't have is removed with the rest of the old flow.
    const oldPreparation = getPreparationProcess(session.getProcesses())
    if (oldPreparation && !generated.some((process) => process.id === oldPreparation.id)) {
      session.removeProcess(oldPreparation.id)
    }
    onAppliedRef.current?.({ mainProcessId, createdMain: !existingMain, replacedSteps })

    jobTracker.dismiss(generationJobKey(recipeId))
    // Part of AI Recipe Creation: the process now waits for the user's review and approval (being
    // in the session — and autosaved — is not approval). The workflow is re-read once the backend
    // knows the result was loaded, which is what enables "Looks good" on the recipe page's card.
    const forWorkflow = workflow?.generationJobId === job.jobId
    RecipeProcessGenerationApi.markApplied(recipeId, job.jobId)
      .then(() => { if (forWorkflow) jobTracker.refresh(workflowJobKey(recipeId)) })
      .catch((error) => console.error('Unable to mark the generated recipe as applied:', error))
    // Accepted, but worth a look: e.g. a prepared component the main process never uses. (Repairs are
    // the backend's own corrections and are already reflected in the result.)
    const warnings = job.result.warnings ?? []
    if (warnings.length > 0) notifyError(warnings.join(' · '))
  }, [session, generationJob, recipeId, existingMain, jobTracker, notifyError, workflow?.generationJobId])

  // A backend without edit support ignores the mode and returns a whole new flow for an edit request:
  // that must never replace the user's process.
  useEffect(() => {
    const job = generationJob?.job
    if (generationJob?.requestedMode !== 'EDIT' || !job || job.status !== 'COMPLETED' || !job.result) return
    if (job.result.mode === 'EDIT' || job.mode === 'EDIT') return
    jobTracker.dismiss(generationJobKey(recipeId))
    RecipeProcessGenerationApi.markApplied(recipeId, job.jobId).catch(() => {})
    notifyError('The server does not support AI editing yet, so nothing was changed.')
  }, [generationJob, jobTracker, recipeId, notifyError])
}
