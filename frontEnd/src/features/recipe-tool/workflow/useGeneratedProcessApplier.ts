import { useCallback, useEffect, useRef } from 'react'
import { httpStatusOf, RecipeProcessGenerationApi } from '../../../api'
import type { RecipeProcessGenerationJobResponse, RecipeProcessGenerationResult } from '../../../types/recipe'
import { PAGE_ID } from '../../../shared/openPage'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { convertGeneratedResultToProcesses } from '../editor/adapters/recipeProcessGenerationConverter'
import { generationJobKey, workflowJobKey } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { getPreparationProcess } from '../model/preparationFlows'
import { useRecipeSession } from '../session/sessionContext'

/** Between two attempts to reach the server, and between two looks at whether another page is done with a result. */
const RETRY_MS = 5_000
/** A page that took a result has finished with it, or given it up, well within this many looks. */
const MAX_LOOKS = 30

const pause = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

/** No answer, or an answer that says "not now": worth asking again. */
const isTemporary = (error: unknown) => {
  const status = httpStatusOf(error)
  return status === undefined || status >= 500 || status === 429
}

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
 * The recipe can be open twice (another tab, a phone). Only one page may load a result: the server hands it to the
 * first that asks, and the others wait until it is saved and then load the recipe. The server hears that the result
 * is in the recipe only once the recipe is saved, so a page closed in between loses nothing.
 *
 * An EDIT request answered with a whole new flow is refused, never applied.
 */
export function useGeneratedProcessApplier({ recipeId, onApplied }: GeneratedProcessApplierOptions) {
  const { notifyError } = useNotifications()
  const session = useRecipeSession()
  const jobTracker = useJobTracker()
  const generationJob = useTrackedJob(generationJobKey(recipeId))
  const workflow = useTrackedJob(workflowJobKey(recipeId))?.job ?? null
  // Read when they are needed, which is after waiting for the server.
  const latestRef = useRef({ session, onApplied })
  useEffect(() => {
    latestRef.current = { session, onApplied }
  })
  const mountedRef = useRef(false)
  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])
  /** A job whose result is in the session but not yet saved, and so not yet reported as applied. */
  const unsavedJobRef = useRef<string | null>(null)

  const handledJobIdsRef = useRef(new Set<string>())

  /** Tells the server the result is in the saved recipe, which is what enables "Looks good" on the recipe page. */
  const reportApplied = useCallback(async (jobId: string) => {
    for (let attempt = 0; attempt < MAX_LOOKS; attempt += 1) {
      try {
        await RecipeProcessGenerationApi.markApplied(recipeId, jobId)
        jobTracker.refresh(workflowJobKey(recipeId))
        return
      } catch (error) {
        console.error('Unable to mark the generated recipe as applied:', error)
        if (!isTemporary(error)) return
        await pause(RETRY_MS)
      }
    }
  }, [recipeId, jobTracker])

  // Usually the save right after applying; after a failed one, whichever save gets through first.
  const saved = session?.saveState.status === 'saved'
  useEffect(() => {
    const jobId = unsavedJobRef.current
    if (!saved || !jobId) return
    unsavedJobRef.current = null
    void reportApplied(jobId)
  }, [saved, reportApplied])

  const apply = useCallback((job: RecipeProcessGenerationJobResponse, result: RecipeProcessGenerationResult) => {
    const { session, onApplied } = latestRef.current
    if (!session) return
    const existingMain = session.getProcesses().find((process) => process.type === 'MAIN') ?? null
    const { processes: generated, mainProcessId, problems } = convertGeneratedResultToProcesses(
      recipeId, result, existingMain, session.getProcesses().map((process) => process.id),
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
    onApplied?.({ mainProcessId, createdMain: !existingMain, replacedSteps })

    jobTracker.dismiss(generationJobKey(recipeId))
    // Part of AI Recipe Creation: the process now waits for the user's review and approval (being
    // in the session — and saved — is not approval).
    unsavedJobRef.current = job.jobId
    void session.saveNow()
    // Accepted, but worth a look: e.g. a prepared component the main process never uses. (Repairs are
    // the backend's own corrections and are already reflected in the result.)
    const warnings = result.warnings ?? []
    if (warnings.length > 0) notifyError(warnings.join(' · '))
  }, [recipeId, jobTracker, notifyError])

  /** Asks the server for the result, and applies it if this page is the one that gets it. */
  const take = useCallback(async (job: RecipeProcessGenerationJobResponse, result: RecipeProcessGenerationResult) => {
    for (let look = 0; look < MAX_LOOKS && mountedRef.current; look += 1) {
      try {
        const { claimed, applied } = await RecipeProcessGenerationApi.claimResult(recipeId, job.jobId, PAGE_ID)
        if (!mountedRef.current) return
        if (claimed) {
          apply(job, result)
          return
        }
        if (applied) {
          // Another page has put it into the saved recipe.
          await latestRef.current.session?.refresh()
          jobTracker.dismiss(generationJobKey(recipeId))
          jobTracker.refresh(workflowJobKey(recipeId))
          return
        }
      } catch (error) {
        console.error('Unable to load the generated recipe:', error)
        if (!isTemporary(error)) break
      }
      await pause(RETRY_MS)
    }
    if (mountedRef.current) notifyError('The steps AI wrote couldn’t be loaded. Reload the page to try again.')
  }, [recipeId, jobTracker, apply, notifyError])

  const appliedByWorkflow = workflow?.generationApplied ? workflow.generationJobId : null
  useEffect(() => {
    if (!session || session.loading || session.loadError || !generationJob) return
    const { job } = generationJob
    // An edit result waits for the user's review instead (useAiProcessEdit).
    if (job.status !== 'COMPLETED' || !job.result || job.result.mode === 'EDIT' || job.mode === 'EDIT') return
    // An edit request answered with a whole new flow is refused by the effect below, never applied.
    if (generationJob.requestedMode === 'EDIT' || handledJobIdsRef.current.has(job.jobId)) return
    // Refining the cook's own steps is no longer offered: such a result, left from before, is never put over them.
    if (job.result.mode === 'REFINE' || job.mode === 'REFINE') return
    handledJobIdsRef.current.add(job.jobId)
    if (appliedByWorkflow === job.jobId) {
      // Loaded into the recipe before, here or elsewhere: it must not go over the edits made since.
      jobTracker.dismiss(generationJobKey(recipeId))
      return
    }
    void take(job, job.result)
  }, [session, generationJob, recipeId, jobTracker, appliedByWorkflow, take])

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
