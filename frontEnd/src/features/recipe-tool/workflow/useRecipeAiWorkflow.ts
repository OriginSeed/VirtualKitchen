import { useCallback, useState } from 'react'
import { httpStatusOf } from '../../../api'
import { RecipeAiWorkflowApi } from '../../../api/recipeAiWorkflowApi'
import type { RecipeAiTaskType } from '../../../types/recipeAiWorkflow'
import { useRecipeSession } from '../session/sessionContext'
import { workflowJobKey } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { errorMessage } from '../../../shared/errors'
import { toTaskSelectionRequest } from './model/workflowSelection'

export type WorkflowAction = 'update' | 'approve' | 'retry' | 'discard' | 'dismiss'

/**
 * AI Recipe Creation for one recipe: the workflow's live state (followed by the app-level
 * JobTracker, so it survives navigating and reloading) plus its actions.
 *
 * Approval is where the editor and the workflow meet: the session is saved first, and the revision
 * that save produced goes with the approval, so the visuals and narration are created from exactly
 * the recipe process the user approved — never from the original AI output or an older save.
 */
export function useRecipeAiWorkflow(recipeId: number) {
  const tracker = useJobTracker()
  const session = useRecipeSession()
  const tracked = useTrackedJob(workflowJobKey(recipeId))
  const [busy, setBusy] = useState<WorkflowAction | null>(null)
  const [error, setError] = useState<string | null>(null)

  const run = useCallback(async (action: WorkflowAction, work: () => Promise<void>) => {
    setBusy(action)
    setError(null)
    try {
      await work()
      return true
    } catch (caught) {
      // The run is no longer where this page thinks it is (another tab or device was quicker): show it as it is.
      if (httpStatusOf(caught) === 409 || httpStatusOf(caught) === 404) void tracker.discover(recipeId)
      setError(errorMessage(caught, 'Something went wrong. Please try again.'))
      return false
    } finally {
      setBusy(null)
    }
  }, [tracker, recipeId])

  /** Saves the session, so the backend holds exactly what the user sees. */
  const saveSteps = useCallback(async () => {
    const saved = await session?.saveNow()
    if (!saved?.ok) {
      throw new Error(`Your latest changes couldn't be saved, so nothing was started. ${saved?.error ?? 'Please try again.'}`)
    }
  }, [session])

  const approve = useCallback(() => run('approve', async () => {
    const workflow = tracked?.job
    if (!workflow || !session) return
    // Approval is a decision about what the user sees now: make sure that is what the backend holds.
    await saveSteps()
    try {
      tracker.applyWorkflow(recipeId, await RecipeAiWorkflowApi.approve(recipeId, workflow.workflowId, session.getPersistedRevision()))
    } catch (caught) {
      // Steps saved on another device: what is on screen is not what would be approved. Show those steps; the user's
      // next click approves them.
      if (httpStatusOf(caught) === 409 && await session.refresh().catch(() => false)) {
        throw new Error('The recipe was changed on another device. You now see those steps: check them, then press “Looks good” again.', { cause: caught })
      }
      throw caught
    }
  }), [run, tracked, session, saveSteps, tracker, recipeId])

  /**
   * New pictures and voice for the steps as they are now. The steps are the user's own, so there is nothing to check
   * first: the run is approved as soon as it exists. What still fits the steps is kept, at no cost.
   */
  const updateMedia = useCallback(() => run('update', async () => {
    if (!session) return
    await saveSteps()
    const created = await RecipeAiWorkflowApi.create(recipeId, {
      selection: toTaskSelectionRequest({ PROCESS: false, VISUALS: true, NARRATION: true }),
    })
    if (created.reused) {
      // Another run (another tab, say) is open for this recipe: show that one.
      tracker.applyWorkflow(recipeId, created)
      return
    }
    try {
      tracker.applyWorkflow(recipeId, await RecipeAiWorkflowApi.approve(recipeId, created.workflowId, session.getPersistedRevision()))
    } catch (caught) {
      // Nothing was started: don't leave a run behind that waits for an approval nobody asked for.
      await RecipeAiWorkflowApi.discard(recipeId, created.workflowId).catch(() => {})
      throw caught
    }
  }), [run, session, saveSteps, tracker, recipeId])

  const retry = useCallback((task: RecipeAiTaskType) => run('retry', async () => {
    const workflow = tracked?.job
    if (!workflow) return
    tracker.applyWorkflow(recipeId, await RecipeAiWorkflowApi.retryTask(recipeId, workflow.workflowId, task))
  }), [run, tracked, tracker, recipeId])

  const discard = useCallback(() => run('discard', async () => {
    const workflow = tracked?.job
    if (!workflow) return
    await RecipeAiWorkflowApi.discard(recipeId, workflow.workflowId)
    tracker.dismiss(workflowJobKey(recipeId))
  }), [run, tracked, tracker, recipeId])

  /** Closes a finished workflow's summary for good (it isn't offered again on reload). */
  const dismiss = useCallback(() => run('dismiss', async () => {
    const workflow = tracked?.job
    if (!workflow) return
    tracker.dismiss(workflowJobKey(recipeId))
    await RecipeAiWorkflowApi.dismiss(recipeId, workflow.workflowId)
  }), [run, tracked, tracker, recipeId])

  return {
    workflow: tracked?.job ?? null,
    connectionLost: tracked?.connectionLost ?? false,
    pollError: tracked?.pollError ?? null,
    busy,
    error,
    updateMedia,
    approve,
    retry,
    discard,
    dismiss,
  }
}
