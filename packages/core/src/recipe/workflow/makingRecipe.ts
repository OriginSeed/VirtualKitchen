import type { RecipeAiTaskType, RecipeAiWorkflowResponse, RecipeAiWorkflowTask } from '../../types/recipeAiWorkflow'
import { friendlyJobError } from '../../errors.ts'

/**
 * What the recipe page's "Making your recipe" card and its header pill show for an AI run: which stage it is at, what
 * the user should do (if anything), and what can be tried again. Pure, so the wording and the rules are tested
 * without React.
 */

/** `check`: waiting for the user to look over the steps. `failed`: something did not finish and can be tried again. */
export type MakingPhase = 'writing' | 'check' | 'making' | 'done' | 'failed'

export type MakingStageState = 'done' | 'now' | 'next' | 'failed'

export type MakingStage = {
  id: 'steps' | 'check' | 'pictures' | 'voice'
  label: string
  state: MakingStageState
}

export type MakingFailure = {
  task: RecipeAiTaskType
  /** "Try again", naming the part when more than one failed. */
  label: string
  /** The voice can't be retried before this instant. */
  availableAt: string | null
}

export type MakingRecipe = {
  workflowId: string
  phase: MakingPhase
  /** New pictures and voice for steps that already exist, rather than a new recipe. */
  isUpdate: boolean
  title: string
  message: string
  stages: MakingStage[]
  /** 0–100 while AI works; null otherwise. */
  percent: number | null
  /** The steps are in the recipe, so they can be approved. */
  ready: boolean
  /** The run makes pictures or voice once the steps are approved. */
  addsMedia: boolean
  failures: MakingFailure[]
  /** Short text for the header while the card is closed; null when there is nothing left to say. */
  pill: string | null
}

const PHASES: Partial<Record<RecipeAiWorkflowResponse['status'], MakingPhase>> = {
  CREATED: 'writing',
  GENERATING_PROCESS: 'writing',
  WAITING_FOR_APPROVAL: 'check',
  RUNNING_DOWNSTREAM_TASKS: 'making',
  PARTIALLY_COMPLETED: 'failed',
  FAILED: 'failed',
  COMPLETED: 'done',
}

const PART: Record<RecipeAiTaskType, string> = { PROCESS: 'steps', VISUALS: 'pictures', NARRATION: 'voice' }

const taskState = (task: RecipeAiWorkflowTask | undefined): MakingStageState => {
  switch (task?.status) {
    case 'COMPLETED': return 'done'
    case 'FAILED': return 'failed'
    case 'RUNNING':
    case 'QUEUED': return 'now'
    default: return 'next'
  }
}

/** The card for a run, or null when there is nothing to show (no run, or a discarded one). */
export const makingRecipe = (workflow: RecipeAiWorkflowResponse | null | undefined): MakingRecipe | null => {
  const phase = workflow ? PHASES[workflow.status] : undefined
  if (!workflow || !phase) return null

  const task = (type: RecipeAiTaskType) => workflow.tasks.find((candidate) => candidate.type === type)
  const selected = (type: RecipeAiTaskType) => workflow.selectedTasks.includes(type)
  const isUpdate = !selected('PROCESS')
  const addsMedia = selected('VISUALS') || selected('NARRATION')

  const stages: MakingStage[] = []
  if (!isUpdate) {
    const steps: MakingStageState = phase === 'check' || phase === 'making' || phase === 'done' ? 'done'
      : phase === 'writing' ? 'now' : taskState(task('PROCESS'))
    stages.push(
      { id: 'steps', label: steps === 'done' ? 'Steps written' : steps === 'failed' ? 'Steps' : 'Writing the steps', state: steps },
      { id: 'check', label: 'Check the steps', state: phase === 'check' ? 'now' : steps === 'done' ? 'done' : 'next' },
    )
  }
  if (selected('VISUALS')) stages.push({ id: 'pictures', label: 'Pictures', state: taskState(task('VISUALS')) })
  if (selected('NARRATION')) stages.push({ id: 'voice', label: 'Voice', state: taskState(task('NARRATION')) })

  const failed = workflow.tasks.filter((candidate) => candidate.status === 'FAILED' && selected(candidate.type))
  const retryable = failed.filter((candidate) => candidate.retryable)
  const failures = retryable.map((candidate): MakingFailure => ({
    task: candidate.type,
    label: retryable.length > 1 ? `Try the ${PART[candidate.type]} again` : 'Try again',
    availableAt: candidate.retryAfter ?? null,
  }))
  const stepsFailed = failed.find((candidate) => candidate.type === 'PROCESS')

  const words = ((): { title: string; message: string; pill: string | null } => {
    const making = isUpdate ? 'Updating pictures & voice' : 'Making your recipe'
    switch (phase) {
      case 'writing':
        return {
          title: making, message: 'AI is writing the steps. You can leave this page; it carries on.',
          pill: `✨ Writing… ${workflow.progressPercent}%`,
        }
      case 'check':
        return isUpdate
          ? { title: making, message: 'AI makes them from the steps as they are now.', pill: '✨ Add pictures & voice' }
          : { title: making, message: 'Look over the steps below. Change anything you like.', pill: '✨ Check the steps' }
      case 'making':
        return {
          title: making, message: 'AI is adding the pictures and voice. You can leave this page; it carries on.',
          pill: `✨ Pictures & voice ${workflow.progressPercent}%`,
        }
      case 'done':
        return isUpdate
          ? { title: 'Pictures & voice updated', message: 'They match your steps again.', pill: null }
          : { title: 'Your recipe is ready', message: addsMedia ? 'The pictures and voice are in.' : 'The steps are saved.', pill: null }
      case 'failed':
        return stepsFailed
          ? { title: 'The steps couldn’t be written', message: friendlyJobError(stepsFailed.errorMessage, 'AI could not write the steps.'), pill: '⚠ Needs a look' }
          : {
            title: `The ${failed.map((candidate) => PART[candidate.type]).join(' and ') || 'pictures and voice'} didn’t finish`,
            message: 'Everything else is saved. Only the missing part is made again.',
            pill: '⚠ Needs a look',
          }
    }
  })()

  return {
    workflowId: workflow.workflowId,
    phase,
    isUpdate,
    ...words,
    stages,
    percent: phase === 'writing' || phase === 'making' ? workflow.progressPercent : null,
    ready: isUpdate || workflow.generationApplied,
    addsMedia,
    failures,
  }
}

/** The card the user closed: it stays closed for the rest of the run, except when it needs them again. */
export type ClosedMakingCard = { workflowId: string; phase: MakingPhase }

const needsUser = (phase: MakingPhase) => phase === 'check' || phase === 'failed'

export const isMakingCardOpen = (making: MakingRecipe | null, closed: ClosedMakingCard | null): boolean => {
  if (!making) return false
  if (closed?.workflowId !== making.workflowId) return true
  return needsUser(making.phase) && closed.phase !== making.phase
}

/** "⚡ up to 5" for a button, or null when it is free or unknown. */
export const creditHint = (estimate: { minCredits: number; maxCredits: number } | null | undefined): string | null => {
  if (!estimate || estimate.maxCredits <= 0) return null
  return estimate.minCredits === estimate.maxCredits ? `⚡ ${estimate.maxCredits}` : `⚡ up to ${estimate.maxCredits}`
}
