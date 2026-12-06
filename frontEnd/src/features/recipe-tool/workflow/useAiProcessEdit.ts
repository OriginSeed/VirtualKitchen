import { useCallback, useMemo, useState } from 'react'
import { RecipeProcessGenerationApi } from '../../../api'
import type { Process } from '../../../types/process'
import type { RecipeProcessEditResult } from '../../../types/recipe'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { clearDraft, draftKeys } from '../../../shared/drafts/draftStore'
import { errorMessage, friendlyJobError } from '../../../shared/errors'
import { applyProcessEdit, describeProcessEdit, ProcessEditConflictError } from '../editor/adapters/recipeProcessEditApplier'
import { serializeProcessForEdit } from '../editor/adapters/recipeProcessEditSerializer'
import type { PendingProcessEdit } from '../editor/components/RecipeProcessGenerationModal'
import { generationJobKey, isTrackedJobActive } from '../jobs/jobTracker'
import { useJobTracker, useTrackedJob } from '../jobs/useJobTracker'
import { useRecipeSession } from '../session/sessionContext'
import type { RunModels } from './model/workflowSelection'

export const GENERATION_STAGE_LABELS: Record<string, string> = {
  QUEUED: 'Queued…',
  BUILDING_PROMPT: 'Reading your recipe…',
  CALLING_MODEL: 'Asking the AI to structure it…',
  VALIDATING_RESPONSE: 'Checking the result…',
  RETRYING: 'Retrying with feedback…',
  COMPLETED: 'Done',
}

export const EDIT_STAGE_LABELS: Record<string, string> = {
  ...GENERATION_STAGE_LABELS,
  BUILDING_PROMPT: 'Reading your flow…',
  CALLING_MODEL: 'Asking the AI for the change…',
}

/**
 * "Edit current flow" where the canvas isn't mounted (phones): asks the AI to change `target` (the recipe's main
 * process), follows the background job, and offers the finished edit for review before applying it as one undoable
 * step — the same job, review and apply the Recipe Editor uses. Mount only while the editor is not mounted.
 */
export function useAiProcessEdit(recipeId: number, target: Process | null) {
  const session = useRecipeSession()
  const { notifySuccess, notifyError } = useNotifications()
  const jobTracker = useJobTracker()
  const generationJob = useTrackedJob(generationJobKey(recipeId))
  const [starting, setStarting] = useState(false)

  const generating = starting || isTrackedJobActive(generationJob)
  const runningMode = starting ? 'EDIT' as const : (isTrackedJobActive(generationJob) ? (generationJob?.job.mode ?? 'CREATE') : null)
  const editableTarget = target && target.nodes.length > 0 ? target : null

  const progress = useMemo(() => {
    if (starting && !isTrackedJobActive(generationJob)) return { percent: 0, stageLabel: GENERATION_STAGE_LABELS.QUEUED }
    if (!generationJob || !isTrackedJobActive(generationJob)) return null
    const { job } = generationJob
    const stageLabel = (job.mode === 'EDIT' ? EDIT_STAGE_LABELS : GENERATION_STAGE_LABELS)[job.stage] ?? job.stage
    return { percent: job.progressPercent, stageLabel: generationJob.connectionLost ? `${stageLabel} (connection lost, retrying…)` : stageLabel }
  }, [starting, generationJob])

  const error = generationJob && !isTrackedJobActive(generationJob)
    ? (generationJob.pollError ?? (generationJob.job.status === 'FAILED'
      ? friendlyJobError(generationJob.job.errorMessage, generationJob.job.mode === 'EDIT' ? 'Unable to apply that change right now.' : 'Unable to generate this recipe right now.')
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

  const runEdit = useCallback(async (instruction: string, modelKeys: RunModels) => {
    if (generating || !session || !editableTarget) return
    setStarting(true)
    try {
      await jobTracker.startGeneration(recipeId, {
        mode: 'EDIT',
        recipeText: instruction,
        modelKeys,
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

  /** Applies the reviewed edit as one undoable step; returns whether it was applied. */
  const applyEdit = useCallback((): boolean => {
    if (!session || !pendingEdit) return false
    const { jobId, edit } = pendingEdit
    const processId = session.resolveProcessId(edit.targetProcessId)
    const process = session.getProcess(processId)
    if (!process) {
      notifyError('The process this change was for no longer exists.')
      finish(jobId)
      return false
    }
    let applied = false
    try {
      const result = applyProcessEdit(process, edit.operations)
      session.recordHistory({ focusProcessId: processId })
      session.addProcess(result.process)
      clearDraft(draftKeys.aiEdit(recipeId))
      notifySuccess(`${edit.summary} Use Undo to revert it.`)
      applied = true
    } catch (caught) {
      notifyError(caught instanceof ProcessEditConflictError ? caught.message : errorMessage(caught, 'Unable to apply this change.'))
    }
    finish(jobId)
    return applied
  }, [session, pendingEdit, finish, notifySuccess, notifyError, recipeId])

  const discardEdit = useCallback(() => {
    if (pendingEdit) finish(pendingEdit.jobId)
  }, [pendingEdit, finish])

  return {
    generating, runningMode, progress, error,
    editTargetName: editableTarget?.name ?? null,
    pendingEditJobId: pendingEdit?.jobId ?? null,
    pendingReview, runEdit, applyEdit, discardEdit,
  }
}
