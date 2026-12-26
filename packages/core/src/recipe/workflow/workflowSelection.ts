import type { RecipeAiTaskSelection, RecipeAiTaskType } from '../../types/recipeAiWorkflow'

/** Which parts of a recipe an AI run makes. Pictures and voice are always made together. */
export type WorkflowTaskSelection = Record<RecipeAiTaskType, boolean>

/** Display and dependency order (the steps first; pictures and voice follow from them). */
const WORKFLOW_TASK_ORDER: readonly RecipeAiTaskType[] = ['PROCESS', 'VISUALS', 'NARRATION']

export const createWorkflowTaskSelection = (selectAll = true): WorkflowTaskSelection => ({
  PROCESS: selectAll,
  VISUALS: selectAll,
  NARRATION: selectAll,
})

/** The request shape the backend expects: each picked part once, in order. The models are the account's. */
export const toTaskSelectionRequest = (selection: WorkflowTaskSelection): RecipeAiTaskSelection => ({
  tasks: WORKFLOW_TASK_ORDER.filter((task) => selection[task]),
  completeExperience: WORKFLOW_TASK_ORDER.every((task) => selection[task]),
})
