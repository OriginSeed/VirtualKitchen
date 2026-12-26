import { useCallback, useMemo, useState } from 'react'
import { RecipeProcessGenerationApi } from '../../../api'
import type { Process } from '../../../types/process'
import type { RecipeProcessEditResult } from '../../../types/recipe'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { errorMessage, friendlyJobError } from '../../../shared/errors'
import { applyProcessEdit, describeProcessEdit, ProcessEditConflictError } from '../editor/adapters/recipeProcessEditApplier'
import { serializeProcessForEdit } from '../editor/adapters/recipeProcessEditSerializer'
import { generationJobKey, isTrackedJobActive } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { useRecipeSession } from '../session/sessionContext'

/** A finished AI edit waiting for the user's review: a list of changes, or a question back. */
export type PendingProcessEdit = {
  summary: string
  /** One human-readable line per change (empty when the AI asked a question instead). */
  changes: string[]
  clarification: string | null
}

/**
 * Asks the AI to change `target` (the recipe's main process), follows the background job, and offers the finished edit
 * for review before applying it as one undoable step. The open editor shows the result, since it edits the same session.
 */
export function useAiProcessEdit(recipeId: number, target: Process | null) {
  const session = useRecipeSession()
  const { notifyError } = useNotifications()
  const jobTracker = useJobTracker()
  const generationJob = useTrackedJob(generationJobKey(recipeId))
  const [starting, setStarting] = useState(false)

  const generating = starting || isTrackedJobActive(generationJob)
  const runningMode = starting ? 'EDIT' as const : (isTrackedJobActive(generationJob) ? (generationJob?.job.mode ?? 'CREATE') : null)
  const editableTarget = target && target.nodes.length > 0 ? target : null

  const progressPercent = isTrackedJobActive(generationJob) ? generationJob?.job.progressPercent ?? 0 : 0

  /** Why the last edit failed, until it is dismissed or another one starts. */
  const failure = !generating && generationJob && (generationJob.job.mode === 'EDIT' || generationJob.requestedMode === 'EDIT')
    ? (generationJob.pollError ?? (generationJob.job.status === 'FAILED'
      ? friendlyJobError(generationJob.job.errorMessage, 'Please try again.')
      : null))
    : null

  // A finished edit waits (the tracked job is kept) until the user applies or discards it.
  const pendingEdit: { jobId: string; edit: RecipeProcessEditResult } | null = useMemo(() => {
    const job = generationJob?.job
    if (!job || job.status !== 'COMPLETED' || !job.result?.edit) return null
    return job.result.mode === 'EDIT' || job.mode === 'EDIT' ? { jobId: job.jobId, edit: job.result.edit } : null
  }, [generationJob])

  const pendingReview = useMemo<PendingProcessEdit | null>(() => {
    if (!pendingEdit || !session) return null
    const process = session.getProcess(session.resolveProcessId(pendingEdit.edit.targetProcessId))
    return {
      summary: pendingEdit.edit.summary,
      clarification: pendingEdit.edit.clarification ?? null,
      changes: process ? describeProcessEdit(process, pendingEdit.edit.operations ?? []) : [],
    }
  }, [pendingEdit, session])

  const runEdit = useCallback(async (instruction: string) => {
    if (generating || !session || !editableTarget) return
    setStarting(true)
    try {
      await jobTracker.startGeneration(recipeId, {
        mode: 'EDIT',
        recipeText: instruction,
        targetProcess: serializeProcessForEdit(editableTarget, session.getProcesses()),
        selectedNodeId: null,
      })
    } finally {
      setStarting(false)
    }
  }, [generating, session, editableTarget, jobTracker, recipeId])

  const finish = useCallback((jobId: string) => {
    jobTracker.dismiss(generationJobKey(recipeId))
    RecipeProcessGenerationApi.markApplied(recipeId, jobId)
      .catch((caught) => console.error('Unable to mark the AI edit as handled:', caught))
  }, [jobTracker, recipeId])

  /** Applies the reviewed edit as one undoable step; returns what changed, or null when it couldn't be applied. */
  const applyEdit = useCallback((): { processId: number; nodeIds: string[]; summary: string } | null => {
    if (!session || !pendingEdit) return null
    const { jobId, edit } = pendingEdit
    const processId = session.resolveProcessId(edit.targetProcessId)
    const process = session.getProcess(processId)
    if (!process) {
      notifyError('The steps this change was for no longer exist.')
      finish(jobId)
      return null
    }
    let applied: { processId: number; nodeIds: string[]; summary: string } | null = null
    try {
      const result = applyProcessEdit(process, edit.operations)
      session.recordHistory({ focusProcessId: processId })
      session.addProcess(result.process)
      applied = { processId, nodeIds: [...result.changedNodeIds], summary: edit.summary }
    } catch (caught) {
      notifyError(caught instanceof ProcessEditConflictError ? caught.message : errorMessage(caught, 'Unable to apply this change.'))
    }
    finish(jobId)
    return applied
  }, [session, pendingEdit, finish, notifyError])

  const discardEdit = useCallback(() => {
    if (pendingEdit) finish(pendingEdit.jobId)
  }, [pendingEdit, finish])

  const dismissFailure = useCallback(() => jobTracker.dismiss(generationJobKey(recipeId)), [jobTracker, recipeId])

  return {
    generating, runningMode, progressPercent, failure, dismissFailure,
    pendingEditJobId: pendingEdit?.jobId ?? null,
    pendingReview, runEdit, applyEdit, discardEdit,
  }
}
